package com.shinibourne.dutchman.data.asia

import android.content.Context

class PrefsKeywordCache(context: Context) : KeywordCache {
    private val prefs = context.applicationContext.getSharedPreferences("asia", Context.MODE_PRIVATE)

    override var tokusatsuId: Int?
        get() = prefs.getInt(KEY, -1).takeIf { it > 0 }
        set(value) {
            prefs.edit().putInt(KEY, value ?: -1).apply()
        }

    private companion object {
        const val KEY = "tokusatsu_keyword_id"
    }
}
