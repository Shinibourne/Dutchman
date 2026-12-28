package com.shinibourne.dutchman.search

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchMapperTest {

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    private fun parse(json: String): TmdbSearchResponse =
        checkNotNull(moshi.adapter(TmdbSearchResponse::class.java).fromJson(json))

    private val json = """
        {"page":1,"total_pages":1,"total_results":7,"results":[
          {"id":1,"media_type":"movie","title":"Dune","poster_path":"/dune.jpg","vote_average":8.04,"release_date":"2021-09-15"},
          {"id":2,"media_type":"tv","name":"Dune: Prophecy","poster_path":"/p.jpg","vote_average":7.5,"first_air_date":"2024-11-17"},
          {"id":3,"media_type":"person","name":"Dune Person","profile_path":"/x.jpg",
            "known_for":[{"id":9,"media_type":"movie","title":"Nested"}]},
          {"id":4,"media_type":"movie","title":"Dune Unfinished","poster_path":null,"vote_average":0,"release_date":""},
          {"id":5,"media_type":"movie","title":"No Date"},
          {"id":6,"media_type":"collection","name":"Dune collection"},
          {"id":7,"media_type":"movie","title":"  "}
        ]}
    """.trimIndent()

    @Test
    fun keepsMoviesAndTvAndDropsPeopleAndOtherTypes() {
        val hits = SearchMapper.tmdbHits(parse(json), "https://img")
        assertEquals(listOf(1, 2, 4, 5), hits.map { it.id })
        assertEquals(listOf(SearchKind.MOVIE, SearchKind.TV, SearchKind.MOVIE, SearchKind.MOVIE), hits.map { it.kind })
    }

    @Test
    fun movieUsesTitleAndReleaseDateAndTvUsesNameAndFirstAirDate() {
        val (movie, tv) = SearchMapper.tmdbHits(parse(json), "https://img")
        assertEquals("Dune", movie.title)
        assertEquals("2021", movie.year)
        assertEquals(8.04, movie.rating!!, 0.0)
        assertEquals("https://img/dune.jpg", movie.imageUrl)
        assertEquals("2021 · ★ 8.0", movie.subtitle)
        assertEquals("Dune: Prophecy", tv.title)
        assertEquals("2024", tv.year)
    }

    @Test
    fun missingPosterDateAndRatingBecomeNull() {
        val hits = SearchMapper.tmdbHits(parse(json), "https://img")
        val unrated = hits.first { it.id == 4 }
        assertNull(unrated.imageUrl)
        assertNull(unrated.year)
        assertNull(unrated.rating)
        assertNull(unrated.subtitle)
        val bare = hits.first { it.id == 5 }
        assertNull(bare.imageUrl)
        assertNull(bare.year)
        assertNull(bare.rating)
    }

    @Test
    fun emptyResponseGivesNoHits() {
        assertEquals(emptyList<Any>(), SearchMapper.tmdbHits(parse("""{"results":[]}"""), "https://img"))
    }

    @Test
    fun animeHitsUseTitleYearAndScoreOutOfTen() {
        val hits = SearchMapper.animeHits(
            listOf(
                AnimeMedia(id = 10, english = null, romaji = "Sousou no Frieren", cover = "c", score = 91, startDate = "2023-09-29"),
                AnimeMedia(id = 11, english = "Unscored", romaji = null, score = 0, startDate = null)
            )
        )
        val (frieren, unscored) = hits
        assertEquals(SearchKind.ANIME, frieren.kind)
        assertEquals("Sousou no Frieren", frieren.title)
        assertEquals("2023", frieren.year)
        assertEquals(9.1, frieren.rating!!, 0.0001)
        assertEquals("c", frieren.imageUrl)
        assertNull(unscored.rating)
        assertNull(unscored.year)
        assertNull(unscored.imageUrl)
    }
}
