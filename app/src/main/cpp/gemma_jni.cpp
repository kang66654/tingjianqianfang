#include <jni.h>
#include <android/log.h>

#include "llama.h"
#include "ggml-backend.h"
#include "chat.h"
#include "common.h"
#include "sampling.h"
#include "mtmd.h"
#include "mtmd-helper.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

constexpr const char * TAG = "GemmaJNI";
constexpr int MAX_OUTPUT_TOKENS = 128;
std::mutex g_mutex;
std::once_flag g_backend_once;

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

struct Engine {
    llama_model * model = nullptr;
    llama_context * context = nullptr;
    mtmd_context * media = nullptr;
    const llama_vocab * vocab = nullptr;
    common_sampler * sampler = nullptr;
    common_chat_templates_ptr templates;

    ~Engine() {
        if (sampler) common_sampler_free(sampler);
        templates.reset();
        if (media) mtmd_free(media);
        if (context) llama_free(context);
        if (model) llama_model_free(model);
    }
};

std::string jstringToUtf8(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) throw std::runtime_error("无法读取文本参数");
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void throwJava(JNIEnv * env, const char * message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}

std::string formatAudioPrompt(Engine & engine, const std::string & prompt) {
    common_chat_msg message;
    message.role = "user";
    message.content = prompt + "\n" + mtmd_default_marker();

    common_chat_templates_inputs inputs;
    inputs.messages = {message};
    inputs.add_generation_prompt = true;
    inputs.use_jinja = true;
    inputs.add_bos = true;
    inputs.add_eos = false;
    inputs.enable_thinking = false;
    return common_chat_templates_apply(engine.templates.get(), inputs).prompt.str();
}

std::string infer(Engine & engine, const std::vector<float> & samples, const std::string & prompt) {
    if (samples.size() < 1600) throw std::runtime_error("语音太短，请完整说出需求");

    llama_memory_clear(llama_get_memory(engine.context), true);
    common_sampler_reset(engine.sampler);

    mtmd_bitmap * rawBitmap = mtmd_bitmap_init_from_audio(samples.size(), samples.data());
    if (!rawBitmap) throw std::runtime_error("无法读取语音数据");
    std::unique_ptr<mtmd_bitmap, decltype(&mtmd_bitmap_free)> bitmap(rawBitmap, mtmd_bitmap_free);

    const std::string formatted = formatAudioPrompt(engine, prompt);
    const std::string marker = mtmd_default_marker();
    std::vector<std::string> segments;
    size_t start = 0;
    size_t markerPos = 0;
    while ((markerPos = formatted.find(marker, start)) != std::string::npos) {
        segments.push_back(formatted.substr(start, markerPos - start));
        start = markerPos + marker.size();
    }
    segments.push_back(formatted.substr(start));
    if (segments.size() != 2) throw std::runtime_error("语音提示格式不正确");

    mtmd_input_text before{segments[0].data(), segments[0].size(), false, true};
    mtmd_input_text after{segments[1].data(), segments[1].size(), false, true};
    mtmd_input_part textBefore{&before, nullptr};
    mtmd_input_part audioPart{nullptr, bitmap.get()};
    mtmd_input_part textAfter{&after, nullptr};
    const mtmd_input_part * parts[] = {&textBefore, &audioPart, &textAfter};

    mtmd_input_chunks * rawChunks = mtmd_input_chunks_init();
    if (!rawChunks) throw std::runtime_error("无法创建语音输入");
    std::unique_ptr<mtmd_input_chunks, decltype(&mtmd_input_chunks_free)> chunks(rawChunks, mtmd_input_chunks_free);
    int result = mtmd_tokenize_from_parts(engine.media, chunks.get(), parts, 3, true);
    if (result != 0) throw std::runtime_error("语音编码失败，请换一段清晰的语音");

    llama_pos nPast = 0;
    result = mtmd_helper_eval_chunks(
        engine.media, engine.context, chunks.get(), 0, 0, 512, true, &nPast
    );
    if (result != 0) throw std::runtime_error("本地语音理解失败");
    if (nPast > 4096 - MAX_OUTPUT_TOKENS - 8) throw std::runtime_error("语音过长，请缩短后再试");

    common_batch batch(engine.context);
    std::string output;
    output.reserve(512);
    for (int i = 0; i < MAX_OUTPUT_TOKENS; ++i) {
        const llama_token token = common_sampler_sample(engine.sampler, engine.context, -1);
        common_sampler_accept(engine.sampler, token, true);
        if (llama_vocab_is_eog(engine.vocab, token)) break;
        output += common_token_to_piece(engine.vocab, token, false);

        batch.clear();
        batch.add(token, nPast++, 0, true);
        if (llama_process(engine.context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
            throw std::runtime_error("本地生成中断，请重试");
        }
    }
    LOGI("local output: %s", output.c_str());
    return output;
}

Engine * fromHandle(jlong handle) {
    auto * engine = reinterpret_cast<Engine *>(handle);
    if (!engine) throw std::runtime_error("本地模型已关闭");
    return engine;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_tjqf_guide_core_local_GemmaNative_nativeLoad(
    JNIEnv * env, jobject, jstring modelPath, jstring projectorPath, jint threadCount
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    try {
        std::call_once(g_backend_once, [] {
            llama_backend_init();
            ggml_backend_load_all();
        });
        auto engine = std::make_unique<Engine>();
        const std::string model = jstringToUtf8(env, modelPath);
        const std::string projector = jstringToUtf8(env, projectorPath);
        const int threads = std::max(2, std::min(6, static_cast<int>(threadCount)));

        llama_model_params modelParams = llama_model_default_params();
        modelParams.n_gpu_layers = 0;
        engine->model = llama_model_load_from_file(model.c_str(), modelParams);
        if (!engine->model) throw std::runtime_error("Gemma 4 模型加载失败，请重新下载模型");

        llama_context_params contextParams = llama_context_default_params();
        contextParams.n_ctx = 4096;
        contextParams.n_batch = 512;
        contextParams.n_ubatch = 512;
        contextParams.n_threads = threads;
        contextParams.n_threads_batch = threads;
        contextParams.no_perf = true;
        engine->context = llama_init_from_model(engine->model, contextParams);
        if (!engine->context) throw std::runtime_error("运行内存不足，无法创建 Gemma 4 上下文");
        engine->vocab = llama_model_get_vocab(engine->model);

        mtmd_context_params mediaParams = mtmd_context_params_default();
        mediaParams.use_gpu = false;
        mediaParams.print_timings = false;
        mediaParams.warmup = false;
        mediaParams.n_threads = threads;
        engine->media = mtmd_init_from_file(projector.c_str(), engine->model, mediaParams);
        if (!engine->media) throw std::runtime_error("Gemma 4 语音投影模型加载失败");
        if (!mtmd_support_audio(engine->media)) throw std::runtime_error("该模型不支持语音输入");
        const int sampleRate = mtmd_get_audio_sample_rate(engine->media);
        if (sampleRate != 16000) throw std::runtime_error("模型要求的音频采样率不是 16kHz");

        engine->templates = common_chat_templates_init(engine->model, "");
        common_params_sampling sampling;
        sampling.temp = 0.0f;
        sampling.top_k = 1;
        sampling.top_p = 1.0f;
        sampling.min_p = 0.0f;
        sampling.penalty_last_n = 0;
        engine->sampler = common_sampler_init(engine->model, sampling);
        if (!engine->sampler) throw std::runtime_error("本地采样器初始化失败");
        LOGI("Gemma 4 E2B loaded, threads=%d", threads);
        return reinterpret_cast<jlong>(engine.release());
    } catch (const std::exception & e) {
        LOGE("load failed: %s", e.what());
        throwJava(env, e.what());
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_tjqf_guide_core_local_GemmaNative_nativeInferAudio(
    JNIEnv * env, jobject, jlong handle, jshortArray pcm, jstring prompt
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    try {
        Engine * engine = fromHandle(handle);
        if (!pcm) throw std::runtime_error("没有收到语音");
        const jsize count = env->GetArrayLength(pcm);
        std::vector<jshort> input(static_cast<size_t>(count));
        env->GetShortArrayRegion(pcm, 0, count, input.data());
        std::vector<float> samples(static_cast<size_t>(count));
        std::transform(input.begin(), input.end(), samples.begin(), [](jshort value) {
            return static_cast<float>(value) / 32768.0f;
        });
        const std::string output = infer(*engine, samples, jstringToUtf8(env, prompt));
        return env->NewStringUTF(output.c_str());
    } catch (const std::exception & e) {
        LOGE("inference failed: %s", e.what());
        throwJava(env, e.what());
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_tjqf_guide_core_local_GemmaNative_nativeClose(JNIEnv *, jobject, jlong handle) {
    std::lock_guard<std::mutex> lock(g_mutex);
    delete reinterpret_cast<Engine *>(handle);
}
