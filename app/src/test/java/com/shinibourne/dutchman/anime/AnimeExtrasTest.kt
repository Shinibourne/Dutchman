package com.shinibourne.dutchman.anime

import com.shinibourne.dutchman.data.anime.AniListParser
import com.shinibourne.dutchman.data.anime.AnimeExtrasMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeExtrasTest {

    private fun node(id: Int, type: String = "ANIME", english: String? = "Title $id", romaji: String? = "Romaji $id", year: Int? = 2010) =
        """{"id":$id,"type":"$type","format":"TV","title":{"english":${english?.let { "\"$it\"" }},"romaji":${romaji?.let { "\"$it\"" }}},
            "coverImage":{"large":"c$id.jpg"},"startDate":{"year":${year ?: "null"}}}"""

    private fun edge(type: String, node: String) = """{"relationType":"$type","node":$node}"""

    private fun response(edges: List<String>, recs: List<String>) =
        """{"data":{"Media":{"id":16498,"relations":{"edges":[${edges.joinToString(",")}]},
            "recommendations":{"nodes":[${recs.joinToString(",")}]}}}}"""

    private fun rec(node: String?) = """{"mediaRecommendation":${node ?: "null"}}"""

    @Test fun relationsKeepOnlyAnimeOfTheListedTypes() {
        val extras = AniListParser.extras(
            response(
                listOf(
                    edge("SEQUEL", node(2)),
                    edge("ADAPTATION", node(3)),
                    edge("CHARACTER", node(4)),
                    edge("OTHER", node(5)),
                    edge("SIDE_STORY", node(6, type = "MANGA")),
                    edge("SUMMARY", node(7))
                ),
                emptyList()
            ),
            currentId = 1
        )
        assertEquals(listOf(2, 7), extras.related.map { it.id })
    }

    @Test fun relationsAreOrderedPrequelSequelParentThenByYear() {
        val extras = AniListParser.extras(
            response(
                listOf(
                    edge("SPIN_OFF", node(10, year = 2019)),
                    edge("SIDE_STORY", node(11, year = 2014)),
                    edge("PARENT", node(12, year = 2000)),
                    edge("SEQUEL", node(13, year = 2017)),
                    edge("ALTERNATIVE", node(14, year = null)),
                    edge("PREQUEL", node(15, year = 2011)),
                    edge("SUMMARY", node(16, year = 2013))
                ),
                emptyList()
            ),
            currentId = 1
        )
        assertEquals(listOf(15, 13, 12, 16, 11, 10, 14), extras.related.map { it.id })
    }

    @Test fun relationChipLabels() {
        val extras = AniListParser.extras(
            response(
                listOf(
                    edge("PREQUEL", node(1)), edge("SEQUEL", node(2)), edge("PARENT", node(3)),
                    edge("SIDE_STORY", node(4)), edge("SPIN_OFF", node(5)), edge("ALTERNATIVE", node(6)),
                    edge("SUMMARY", node(7))
                ),
                emptyList()
            ),
            currentId = 99
        )
        assertEquals(
            listOf("Prequel", "Sequel", "Main story", "Side story", "Spin-off", "Alternative", "Recap"),
            extras.related.map { it.label }
        )
        assertEquals(null, AnimeExtrasMapper.chipLabel("ADAPTATION"))
    }

    @Test fun relationsDropTheCurrentAnimeAndRepeats() {
        val extras = AniListParser.extras(
            response(listOf(edge("SEQUEL", node(1)), edge("SEQUEL", node(2)), edge("SIDE_STORY", node(2))), emptyList()),
            currentId = 1
        )
        assertEquals(listOf(2), extras.related.map { it.id })
    }

    @Test fun titleIsEnglishThenRomaji() {
        val extras = AniListParser.extras(
            response(
                listOf(edge("SEQUEL", node(2, english = "English")), edge("PREQUEL", node(3, english = null))),
                emptyList()
            ),
            currentId = 1
        )
        assertEquals(listOf("Romaji 3", "English"), extras.related.map { it.title })
        assertEquals("c3.jpg", extras.related.first().cover)
        assertEquals(2010, extras.related.first().year)
    }

    @Test fun recommendationsDropNullsNonAnimeTheCurrentIdAndRepeats() {
        val extras = AniListParser.extras(
            response(
                emptyList(),
                listOf(
                    rec(node(2)), rec(null), rec(node(3, type = "MANGA")), rec(node(1)),
                    rec(node(2)), rec(node(4)), """{"mediaRecommendation":null}""", "{}"
                )
            ),
            currentId = 1
        )
        assertEquals(listOf(2, 4), extras.recommendations.map { it.id })
        assertTrue(extras.recommendations.all { it.label == null })
    }

    @Test fun recommendationsAreCappedAtFifteen() {
        val extras = AniListParser.extras(response(emptyList(), (2..40).map { rec(node(it)) }), currentId = 1)
        assertEquals((2..16).toList(), extras.recommendations.map { it.id })
    }

    @Test fun missingRelationsAndRecommendationsGiveEmptyRows() {
        val extras = AniListParser.extras("""{"data":{"Media":{"id":1}}}""", currentId = 1)
        assertTrue(extras.related.isEmpty())
        assertTrue(extras.recommendations.isEmpty())
    }
}
