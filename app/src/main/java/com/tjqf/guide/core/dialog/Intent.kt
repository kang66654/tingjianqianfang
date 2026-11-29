package com.tjqf.guide.core.dialog

import org.json.JSONObject

/**
 * 统一的意图协议：云端 Omni 与本地 Gemma 都输出同一份结构，
 * 上层（导航 / 寻物 / 播报）不需要知道这句话是谁解析的。
 */
enum class IntentAction {
    NAVIGATE,   // 去某个目的地
    FIND,       // 找某个物品
    DESCRIBE,   // 描述前方画面
    REPEAT,     // 重播上一条引导
    SELECT,     // 在候选里选第几个（1 起）
    CONFIRM,    // 确认 / 否定上一条提议
    STOP,       // 退出连续对话
    CHAT,       // 普通问答，直接播报 reply
    ADD_COMMAND,// 添加一条首页常用指令
    UNKNOWN     // 没听懂，需要澄清
}

data class IntentResult(
    val action: IntentAction,
    val destination: String = "",
    val target: String = "",
    val index: Int = 0,
    val confirm: Boolean = true,
    val reply: String = "",
    val command: String = "",
    val engine: String = ENGINE_CLOUD
) {
    companion object {
        const val ENGINE_CLOUD = "cloud"
        const val ENGINE_LOCAL = "local"

        fun unknown(engine: String, reason: String = "") =
            IntentResult(IntentAction.UNKNOWN, reply = reason, engine = engine)

        /**
         * 从模型输出里解析意图。模型可能在 JSON 前后带解释文字，
         * 这里截取第一段完整的花括号内容再解析，解析失败返回 null。
         */
        fun parse(raw: String, engine: String): IntentResult? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return runCatching {
                val o = JSONObject(raw.substring(start, end + 1))
                val action = when (o.optString("action").trim().lowercase()) {
                    "navigate" -> IntentAction.NAVIGATE
                    "find", "find_object" -> IntentAction.FIND
                    "describe", "describe_scene" -> IntentAction.DESCRIBE
                    "repeat" -> IntentAction.REPEAT
                    "select" -> IntentAction.SELECT
                    "confirm" -> IntentAction.CONFIRM
                    "stop", "exit" -> IntentAction.STOP
                    "chat" -> IntentAction.CHAT
                    "add_command" -> IntentAction.ADD_COMMAND
                    else -> IntentAction.UNKNOWN
                }
                IntentResult(
                    action = action,
                    destination = o.optString("destination").trim(),
                    target = o.optString("target").trim(),
                    index = o.optInt("index", 0),
                    confirm = o.optBoolean("confirm", true),
                    reply = o.optString("reply").trim(),
                    command = o.optString("command").trim(),
                    engine = engine
                )
            }.getOrNull()
        }
    }
}

/** 模型侧工具定义与系统提示，云端和本地共用同一套说法 */
object IntentPrompt {

    const val TOOL_NAME = "perform_action"

    /** 云端 function calling 的 parameters schema */
    const val TOOL_PARAMETERS = """
{
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "enum": ["navigate","find","describe","repeat","select","confirm","stop","chat","add_command","unknown"],
      "description": "用户这句话要执行的动作"
    },
    "destination": {"type": "string", "description": "action 为 navigate 时的目的地，保留用户原话里的地名"},
    "target": {"type": "string", "description": "action 为 find 时要找的物品名"},
    "index": {"type": "integer", "description": "action 为 select 时选择的序号，从 1 开始"},
    "confirm": {"type": "boolean", "description": "action 为 confirm 时，肯定为 true，否定为 false"},
    "reply": {"type": "string", "description": "action 为 chat 或 unknown 时要对用户说的话，简短口语"},
    "command": {"type": "string", "description": "action 为 add_command 时要保存的用户指令原话"}
  },
  "required": ["action"]
}
"""

    const val TOOL_DESCRIPTION =
        "理解盲人用户的一句话，并给出要执行的动作。任何用户输入都必须调用这个函数，不要直接回答纯文本。"

    /** 系统提示：要求模型结合会话状态理解指代、否定和口语 */
    fun system(state: DialogueState): String = """
你是「听见前方」的语音助手，服务对象是盲人用户。你的任务是听懂用户想做什么，而不是闲聊。

规则：
1. 每一次用户说话，你都必须调用 $TOOL_NAME 函数，且只调用一次。
2. 结合下面的会话状态理解指代：例如「换一个」「第二个」「不要这个」「就去刚才说的那里」。
3. 用户说去某地、找某物、问前方有什么时，分别用 navigate、find、describe。describe 时如果会话有画面，reply 必须根据真实画面用不超过 60 字说明主要物体、障碍和可通行方向；没有画面时 reply 留空，禁止编造。
4. 「我要出门」「我在房间」「门在哪」「帮我找门」这类话本质是想找门出去，用 find 且 target 填「门」。
5. 用户在否定（「不是」「别去」「换一个」）时不要沿用上一个目的地，action 用 confirm 且 confirm=false，或用 select 选择新序号。
6. 「再说一遍」「没听清」用 repeat；「退出」「不用了」「结束」用 stop。
7. 听不清或无法判断时用 unknown，并在 reply 里用一句话追问，例如「你想去哪里，还是想找东西？」。
8. 其余正常问答用 chat，reply 不超过 40 字，语气简短温和。
9. 不要编造地点、距离或物品位置，你只负责理解意图。
10. 如果会话状态显示正在等待添加常用指令，用 add_command，并把用户整句指令放进 command。

${state.promptContext()}
""".trim()

    /** 本地 Gemma 直接理解音频；提示尽量短，降低端侧首字延迟。 */
    fun localAudioPrompt(state: DialogueState): String = """
你是「听见前方」的离线语音助手，服务对象是盲人。用户输入是一段中文语音。
直接理解目的，不要转写，不要编造地点、距离或物品位置。结合会话状态理解「第二个」「换一个」「不要」。
「我要出门」「我在房间」「门在哪」这类话用 find，target 填「门」。
action 只能是 navigate（destination）、find（target）、describe、repeat、select（index）、confirm（confirm 真/假）、stop、chat（reply 不超 30 字）、unknown（reply 一句话追问）。
只输出一个 JSON，不要解释或 Markdown：
{"action":"unknown","destination":"","target":"","index":0,"confirm":true,"reply":""}

${state.promptContext()}
""".trim()
}
