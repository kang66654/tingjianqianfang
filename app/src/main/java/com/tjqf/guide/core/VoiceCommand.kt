package com.tjqf.guide.core

/**
 * 把盲人的一句话解析成明确指令：找什么 / 去哪 / 描述前方。
 * 只做本地规则匹配，不依赖网络，响应快。
 */
sealed class VoiceCommand {
    data class Find(val target: String) : VoiceCommand()
    data class Navigate(val destination: String) : VoiceCommand()
    data object Describe : VoiceCommand()
    data object Repeat : VoiceCommand()
    data class Unknown(val reason: String) : VoiceCommand()
}

/**
 * 标签归一与匹配：用户口语、云端大模型返回、本地 YOLO 输出的 label 可能说法不一，
 * 这里统一到规范名，并用「同义别名 + 子串包含」判断两个标签是不是同一个物体。
 *
 * 这样找物不再被固定类别锁死——充电宝、移动电源、钥匙、眼镜、充电器等任意物品，
 * 只要云端或本地检测到，都能和用户说的话对上。
 */
object LabelMatcher {

    /** 规范名 → 全部别名（含规范名自身）。新增类别直接在这里补即可。 */
    private val ALIASES: Map<String, List<String>> = linkedMapOf(
        "水杯" to listOf("水杯", "杯子", "茶杯", "马克杯", "保温杯", "口杯", "玻璃杯"),
        "瓶子" to listOf("瓶子", "水瓶", "矿泉水", "饮料瓶", "塑料瓶"),
        "手机" to listOf("手机", "电话", "智能手机"),
        "充电宝" to listOf("充电宝", "移动电源", "电源", "电池"),
        "充电器" to listOf("充电器", "充电头", "电源适配器", "快充", "充电线"),
        "钥匙" to listOf("钥匙", "锁匙"),
        "眼镜" to listOf("眼镜", "墨镜", "近视镜", "老花镜", "眼镜框"),
        "耳机" to listOf("耳机", "蓝牙耳机", "耳塞", "耳麦"),
        "手表" to listOf("手表", "腕表", "手环", "智能手表"),
        "门" to listOf("门", "门口", "门框", "门板", "大门", "房门"),
        "楼梯" to listOf("楼梯", "台阶", "扶梯", "楼梯间", "阶梯"),
        "垃圾桶" to listOf("垃圾桶", "垃圾箱", "废纸篓", "果皮箱"),
        "开关" to listOf("开关", "灯开关", "面板"),
        "插座" to listOf("插座", "插排", "电源插座", "拖线板"),
        "交通标志" to listOf("交通标志", "路标", "指示牌", "标志牌"),
        "轮椅" to listOf("轮椅"),
        "拐杖" to listOf("拐杖", "手杖", "拐棍", "助行器"),
        "书本" to listOf("书本", "书", "课本", "笔记本"),
        "笔记本电脑" to listOf("笔记本电脑", "笔记本", "电脑", "手提电脑"),
        "椅子" to listOf("椅子", "凳子", "座椅", "板凳"),
        "餐桌" to listOf("餐桌", "饭桌", "桌子", "桌面"),
        "沙发" to listOf("沙发"),
        "床" to listOf("床"),
        "电视" to listOf("电视", "屏幕", "电视机"),
        "键盘" to listOf("键盘"),
        "鼠标" to listOf("鼠标"),
        "遥控器" to listOf("遥控器", "遥控"),
        "盆栽" to listOf("盆栽", "绿植", "植物", "花", "花盆"),
        "时钟" to listOf("时钟", "钟表", "挂钟"),
        "花瓶" to listOf("花瓶"),
        "剪刀" to listOf("剪刀"),
        "背包" to listOf("背包", "书包", "双肩包"),
        "手提包" to listOf("手提包", "包", "挎包"),
        "行李箱" to listOf("行李箱", "箱子", "拉杆箱"),
        "雨伞" to listOf("雨伞", "伞"),
        "碗" to listOf("碗"),
        "人" to listOf("人", "有人", "路人", "行人"),
        "拖把" to listOf("拖把", "墩布"),
        "自行车" to listOf("自行车", "单车"),
        "汽车" to listOf("汽车", "轿车"),
        "摩托车" to listOf("摩托车", "摩托", "电动车"),
        "红绿灯" to listOf("红绿灯", "交通灯", "信号灯")
    )

    /** 别名 → 规范名；按别名长度降序，长的（更具体）优先匹配，避免「包」吃掉「背包」。 */
    private val aliasList: List<Pair<String, String>> = ALIASES
        .flatMap { (canonical, words) -> words.map { it to canonical } }
        .sortedByDescending { it.first.length }

    private fun canonicalOf(text: String): String? =
        aliasList.firstOrNull { (alias, _) -> text.contains(alias) }?.second

    private fun norm(s: String): String =
        s.trim().replace(" ", "").replace("　", "")

    private val FIND_PREFIXES = listOf("帮我找", "我要找", "我想找", "找一下", "寻找", "找找", "找", "帮我看看")
    private val FIND_SUFFIXES = listOf(
        "在哪里", "在什么地方", "在哪儿", "在哪呢", "在哪", "哪儿", "哪里",
        "什么地方", "在吗", "有没有", "一下", "呢", "吗", "呀", "啊", "吧"
    )

    /** 把「帮我找充电宝 / 移动电源在哪」归一到规范名「充电宝」；无别名时去掉前后缀返回原词。 */
    fun normalizeFindTarget(raw: String): String {
        val text = norm(raw)
        if (text.isEmpty()) return ""
        canonicalOf(text)?.let { return it }
        var t = text
        for (p in FIND_PREFIXES) if (t.startsWith(p)) { t = t.removePrefix(p); break }
        for (s in FIND_SUFFIXES) if (t.endsWith(s)) { t = t.removeSuffix(s); break }
        if (t.endsWith("在")) t = t.removeSuffix("在")
        return t.trim()
    }

    /** 检测到的 label 是否就是用户要找的 target：同义归一后相同，或互为子串（至少 2 字）。 */
    fun matches(target: String, label: String): Boolean {
        val t = norm(target)
        val l = norm(label)
        if (t.isEmpty() || l.isEmpty()) return false
        if (t == l) return true
        val ct = canonicalOf(t) ?: t
        val cl = canonicalOf(l) ?: l
        if (ct == cl) return true
        return (t.length >= 2 && l.contains(t)) || (l.length >= 2 && t.contains(l))
    }

    /** 首页快捷入口与提示用的常见物品清单；找物本身不受此清单限制。 */
    val suggestedTargets: List<String> = ALIASES.keys.toList()
}

object VoiceCommandParser {

    private val NAV_WORDS = listOf("图书馆", "教学楼", "食堂", "宿舍", "操场", "超市", "医院", "校门")

    /** 首页快捷入口展示用；找物执行不再受此限制，任意非空目标都能进入找物。 */
    val supportedTargets: List<String> = LabelMatcher.suggestedTargets

    /** 把口语统一成规范物品名（充电宝/移动电源 → 充电宝）。 */
    fun normalizeFindTarget(raw: String): String = LabelMatcher.normalizeFindTarget(raw)

    fun parse(raw: String): VoiceCommand {
        val text = raw.trim().replace(" ", "")
        if (text.isEmpty()) return VoiceCommand.Unknown("没有听清")

        if (listOf("前方有什么", "周围有什么", "前面有什么", "描述", "看看", "有什么").any { text.contains(it) }) {
            return VoiceCommand.Describe
        }
        if (listOf("再说一遍", "重播", "重复").any { text.contains(it) }) {
            return VoiceCommand.Repeat
        }

        val navDest = NAV_WORDS.firstOrNull { text.contains(it) }
        val navIntent = listOf("去", "导航", "路线", "怎么走", "带我去", "带我回").any { text.contains(it) }
        if (navDest != null && (navIntent || text.length <= navDest.length + 2)) {
            return VoiceCommand.Navigate(navDest)
        }

        // 「我在房间 / 我要出门 / 门在哪」本质是想找门出去
        val doorWords = listOf(
            "出门", "出去", "我要出去", "我想出去", "门在哪", "门口", "找门",
            "开门", "走到门", "离开房间", "我在房间", "房间里"
        )
        if (doorWords.any { text.contains(it) }) return VoiceCommand.Find("门")

        // 任意物品找物：充电宝、钥匙、眼镜……归一后长度达标就进入找物，不再限定固定类别
        val target = LabelMatcher.normalizeFindTarget(text)
        if (target.length >= 2) return VoiceCommand.Find(target)

        // 自由目的地：带我去南昌西站 / 导航到人民公园
        val navPrefixes = listOf("导航到", "带我去", "我要去", "我想去", "去", "到")
        val prefix = navPrefixes.firstOrNull { text.startsWith(it) }
        if (prefix != null) {
            val dest = text.removePrefix(prefix).trim()
            if (dest.length >= 2) return VoiceCommand.Navigate(dest)
        }

        if (text.contains("找") || text.contains("在哪") || text.contains("哪里")) {
            return VoiceCommand.Unknown("不知道要找的是什么，请说出物品名字，比如帮我找充电宝")
        }
        return VoiceCommand.Unknown("没有听清")
    }
}
