package com.tjqf.guide.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 常去地点与可寻找物品的本地持久化，设置页显示的数量始终来自这里。 */
class UserLibrary(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("tjqf_user_library", Context.MODE_PRIVATE)

    var places by mutableStateOf(load(KEY_PLACES, DEFAULT_PLACES))
        private set

    var items by mutableStateOf(load(KEY_ITEMS, DEFAULT_ITEMS))
        private set

    fun addPlace(name: String): Boolean {
        val value = name.trim().replace(SEPARATOR, "")
        if (value.length < 2 || places.contains(value)) return false
        places = places + value
        save(KEY_PLACES, places)
        return true
    }

    fun removePlace(name: String) {
        places = places - name
        save(KEY_PLACES, places)
    }

    fun addItem(name: String): Boolean {
        val value = VoiceCommandParser.normalizeFindTarget(name)
        // 开放词表：任意长度 ≥2 的物品都能加入常用清单，不再受固定类别限制
        if (value.length < 2 || items.contains(value)) return false
        items = items + value
        save(KEY_ITEMS, items)
        return true
    }

    fun removeItem(name: String) {
        items = items - name
        save(KEY_ITEMS, items)
    }

    private fun load(key: String, defaults: List<String>): List<String> {
        if (!sp.contains(key)) return defaults
        return sp.getString(key, null).orEmpty().split(SEPARATOR).filter { it.isNotBlank() }
    }

    private fun save(key: String, values: List<String>) {
        sp.edit().putString(key, values.joinToString(SEPARATOR)).apply()
    }

    private companion object {
        const val KEY_PLACES = "places"
        const val KEY_ITEMS = "items"
        const val SEPARATOR = ""
        val DEFAULT_PLACES = listOf("图书馆", "食堂", "宿舍")
        val DEFAULT_ITEMS = listOf("水杯", "瓶子", "手机", "书本", "背包")
    }
}
