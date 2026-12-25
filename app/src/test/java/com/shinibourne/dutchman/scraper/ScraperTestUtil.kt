package com.shinibourne.dutchman.scraper

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.shinibourne.dutchman.data.scraper.ApibayItem
import com.shinibourne.dutchman.data.scraper.EztvResponse

internal object ScraperTestUtil {
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    private fun resource(name: String) =
        ScraperTestUtil::class.java.classLoader!!.getResource(name)!!.readText()

    fun apibay(name: String): List<ApibayItem> {
        val type = Types.newParameterizedType(List::class.java, ApibayItem::class.java)
        return moshi.adapter<List<ApibayItem>>(type).fromJson(resource(name))!!
    }

    fun eztv(name: String): EztvResponse =
        moshi.adapter(EztvResponse::class.java).fromJson(resource(name))!!
}
