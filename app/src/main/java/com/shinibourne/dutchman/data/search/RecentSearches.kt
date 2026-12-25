package com.shinibourne.dutchman.data.search

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

/** The recent-searches list, newest first, as plain functions over a list. */
object RecentSearches {
    const val MAX = 10

    private val adapter = Moshi.Builder().build()
        .adapter<List<String>>(Types.newParameterizedType(List::class.java, String::class.java))

    /** [query] moves to the front; an earlier entry that differs only by case or spacing is replaced. */
    fun add(list: List<String>, query: String): List<String> {
        val normalized = SearchRules.normalize(query)
        if (normalized.isEmpty()) return list
        return (listOf(normalized) + list.filterNot { it.equals(normalized, ignoreCase = true) }).take(MAX)
    }

    fun remove(list: List<String>, query: String): List<String> {
        val normalized = SearchRules.normalize(query)
        return list.filterNot { it.equals(normalized, ignoreCase = true) }
    }

    fun encode(list: List<String>): String = adapter.toJson(list)

    /** An empty list for null or damaged input. */
    fun decode(json: String?): List<String> =
        if (json.isNullOrBlank()) emptyList()
        else try {
            adapter.fromJson(json).orEmpty().filter { it.isNotBlank() }.take(MAX)
        } catch (e: Exception) {
            emptyList()
        }
}
