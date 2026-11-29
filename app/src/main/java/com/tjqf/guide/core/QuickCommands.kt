package com.tjqf.guide.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 首页「常用指令」：用户可自行添加，保存在本地，重启后仍在。
 */
class QuickCommands(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("tjqf_commands", Context.MODE_PRIVATE)

    var items by mutableStateOf(load())
        private set

    fun add(command: String) {
        val text = command.trim()
        if (text.isEmpty() || items.contains(text)) return
        items = items + text
        sp.edit().putString(KEY_ITEMS, items.joinToString(SEPARATOR)).apply()
    }

    fun remove(command: String) {
        if (!items.contains(command)) return
        items = items - command
        sp.edit().putString(KEY_ITEMS, items.joinToString(SEPARATOR)).apply()
    }

    private fun load(): List<String> {
        val raw = sp.getString(KEY_ITEMS, null) ?: return DEFAULTS
        val saved = raw.split(SEPARATOR).filter { it.isNotBlank() }
        return saved.ifEmpty { DEFAULTS }
    }

    companion object {
        private const val KEY_ITEMS = "items"
        private const val SEPARATOR = "\u0001"

        /** 预置的常用指令，全部对应真实可执行的能力 */
        val DEFAULTS = listOf(
            "带我去图书馆",
            "帮我找水杯",
            "前方有什么",
            "带我去食堂"
        )
    }
}
