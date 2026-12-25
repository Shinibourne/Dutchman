package com.shinibourne.dutchman.data.anime

/** A card in the anime page's "Related voyages" and "Similar voyages" rows; [label] is the relation chip, if any. */
data class AnimeRelated(
    val id: Int,
    val title: String,
    val cover: String?,
    val year: Int?,
    val label: String? = null
)

data class AnimeExtras(val related: List<AnimeRelated>, val recommendations: List<AnimeRelated>)

/** Turns AniList's `relations` and `recommendations` of one media into the rows. Pure JVM. */
object AnimeExtrasMapper {
    const val MAX_RECOMMENDATIONS = 15

    /** Relation types worth showing, in the order they are listed first, with their chip labels. */
    private val LABELS = linkedMapOf(
        "PREQUEL" to "Prequel",
        "SEQUEL" to "Sequel",
        "PARENT" to "Main story",
        "SIDE_STORY" to "Side story",
        "SPIN_OFF" to "Spin-off",
        "ALTERNATIVE" to "Alternative",
        "SUMMARY" to "Recap"
    )
    private val LEADING = listOf("PREQUEL", "SEQUEL", "PARENT")

    fun chipLabel(relationType: String?): String? = LABELS[relationType]

    /** [media] is the decoded `Media` object; [currentId] is the page's own anime. */
    fun map(media: Map<*, *>?, currentId: Int): AnimeExtras {
        val edges = ((media?.get("relations") as? Map<*, *>)?.get("edges") as? List<*>).orEmpty()
        val nodes = ((media?.get("recommendations") as? Map<*, *>)?.get("nodes") as? List<*>).orEmpty()
        return AnimeExtras(related(edges, currentId), recommendations(nodes, currentId))
    }

    /** Anime only, the listed relation types only; prequel, sequel and main story first, the rest by start year. */
    fun related(edges: List<*>, currentId: Int): List<AnimeRelated> =
        edges.asSequence()
            .mapNotNull { edge ->
                val e = edge as? Map<*, *> ?: return@mapNotNull null
                val type = e["relationType"] as? String
                val label = LABELS[type] ?: return@mapNotNull null
                val card = card(e["node"] as? Map<*, *>, label) ?: return@mapNotNull null
                Triple(card, LEADING.indexOf(type).let { if (it < 0) LEADING.size else it }, card.year)
            }
            .filter { it.first.id != currentId }
            .distinctBy { it.first.id }
            .sortedWith(compareBy<Triple<AnimeRelated, Int, Int?>> { it.second }.thenBy { it.third ?: Int.MAX_VALUE })
            .map { it.first }
            .toList()

    /** Nulls, non-anime, the current anime and repeats dropped; at most [MAX_RECOMMENDATIONS]. */
    fun recommendations(nodes: List<*>, currentId: Int): List<AnimeRelated> =
        nodes.asSequence()
            .mapNotNull { node -> card(((node as? Map<*, *>)?.get("mediaRecommendation")) as? Map<*, *>, null) }
            .filter { it.id != currentId }
            .distinctBy { it.id }
            .take(MAX_RECOMMENDATIONS)
            .toList()

    private fun card(node: Map<*, *>?, label: String?): AnimeRelated? {
        if (node == null || node["type"] != "ANIME") return null
        val id = (node["id"] as? Number)?.toInt() ?: return null
        val title = node["title"] as? Map<*, *>
        val name = text(title?.get("english")) ?: text(title?.get("romaji")) ?: return null
        return AnimeRelated(
            id = id,
            title = name,
            cover = text((node["coverImage"] as? Map<*, *>)?.get("large")),
            year = ((node["startDate"] as? Map<*, *>)?.get("year") as? Number)?.toInt(),
            label = label
        )
    }

    private fun text(v: Any?): String? = (v as? String)?.takeIf { it.isNotBlank() }
}
