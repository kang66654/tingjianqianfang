package com.tjqf.guide.core.dialog

/**
 * 结构化会话状态：只保留「当前在谈什么」，不把整段聊天记录塞给模型。
 * 云端与本地共用这一份，切换引擎时不需要重放对话。
 */
class DialogueState {

    var turnId: Int = 0
        private set

    /** 上一次执行的动作，用于理解「再走一次」「换一个」 */
    var lastAction: String = ""

    /** 当前目的地（已规划或正在导航） */
    var destination: String = ""

    /** 当前等待用户选择的候选地名 */
    var candidates: List<String> = emptyList()

    /** 当前正在寻找的物品 */
    var findTarget: String = ""

    /** 最近一次给用户的提议，confirm 动作针对它 */
    var pendingOffer: String = ""

    /** 本轮由哪个引擎回答，用于排查与日志 */
    var lastEngine: String = ""

    fun nextTurn(): Int {
        turnId += 1
        return turnId
    }

    fun update(intent: IntentResult) {
        lastEngine = intent.engine
        lastAction = intent.action.name
        when (intent.action) {
            IntentAction.NAVIGATE -> {
                if (intent.destination.isNotBlank()) destination = intent.destination
                candidates = emptyList()
                findTarget = ""
            }

            IntentAction.FIND -> {
                if (intent.target.isNotBlank()) findTarget = intent.target
                candidates = emptyList()
            }

            IntentAction.SELECT -> {
                candidates.getOrNull(intent.index - 1)?.let { destination = it }
            }

            IntentAction.STOP -> reset()
            else -> Unit
        }
    }

    fun reset() {
        lastAction = ""
        destination = ""
        candidates = emptyList()
        findTarget = ""
        pendingOffer = ""
    }

    /** 注入系统提示的上下文，控制在 200 token 以内 */
    fun promptContext(): String {
        val sb = StringBuilder("【会话状态】")
        if (destination.isNotBlank()) sb.append("\n当前目的地：$destination")
        if (findTarget.isNotBlank()) sb.append("\n正在寻找：$findTarget")
        if (candidates.isNotEmpty()) {
            sb.append("\n待选地点：")
            candidates.forEachIndexed { i, name -> sb.append("${i + 1}.$name ") }
            sb.append("\n用户可能直接说序号或「第几个」")
        }
        if (pendingOffer.isNotBlank()) sb.append("\n等待确认：$pendingOffer")
        if (lastAction.isNotBlank()) sb.append("\n上一个动作：$lastAction")
        if (turnId == 0) sb.append("\n（对话刚开始）")
        return sb.toString()
    }
}
