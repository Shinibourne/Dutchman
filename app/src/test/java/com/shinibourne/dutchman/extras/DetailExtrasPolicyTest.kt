package com.shinibourne.dutchman.extras

import com.shinibourne.dutchman.data.api.TmdbExtrasApi
import com.shinibourne.dutchman.data.extras.DetailExtrasPolicy
import com.shinibourne.dutchman.data.extras.DetailExtrasRepository
import com.shinibourne.dutchman.data.model.TmdbCastDto
import com.shinibourne.dutchman.data.model.TmdbCollectionDto
import com.shinibourne.dutchman.data.model.TmdbCollectionPartDto
import com.shinibourne.dutchman.data.model.TmdbCollectionRefDto
import com.shinibourne.dutchman.data.model.TmdbExtrasDto
import com.shinibourne.dutchman.data.model.TmdbRelatedDto
import com.shinibourne.dutchman.data.model.TmdbRelatedPageDto
import com.shinibourne.dutchman.data.model.TmdbVideoDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailExtrasPolicyTest {

    private val today = "2026-12-18"

    private fun part(id: Int, date: String?, title: String = "Film $id") =
        TmdbCollectionPartDto(id = id, title = title, posterPath = "/p$id.jpg", releaseDate = date)

    // --- saga ---

    @Test fun sagaIsSortedByReleaseDateWithUndatedLast() {
        val saga = DetailExtrasPolicy.saga(
            listOf(part(3, "2012-07-20"), part(9, null), part(1, "2005-06-15"), part(2, "2008-07-18"), part(8, "")),
            currentId = 2, today = today
        )
        assertEquals(listOf(1, 2, 3, 9, 8), saga.map { it.id })
    }

    @Test fun sagaNeedsTwoParts() {
        assertTrue(DetailExtrasPolicy.saga(listOf(part(1, "2005-06-15")), 1, today).isEmpty())
        assertTrue(DetailExtrasPolicy.saga(emptyList(), 1, today).isEmpty())
        assertEquals(2, DetailExtrasPolicy.saga(listOf(part(1, "2005-06-15"), part(2, "2008-07-18")), 1, today).size)
    }

    @Test fun sagaMarksTheCurrentFilm() {
        val saga = DetailExtrasPolicy.saga(listOf(part(1, "2005-06-15"), part(2, "2008-07-18")), 2, today)
        assertEquals(listOf(false, true), saga.map { it.current })
    }

    @Test fun futureAndUndatedPartsAreComingAndNotPlayable() {
        val saga = DetailExtrasPolicy.saga(
            listOf(part(1, "2005-06-15"), part(2, "2027-05-01"), part(3, null), part(4, "2026-12-18")),
            currentId = 1, today = today
        )
        val byId = saga.associateBy { it.id }
        assertTrue(byId.getValue(1).playable)
        assertNull(byId.getValue(1).coming)
        assertEquals("Coming 2027", byId.getValue(2).coming)
        assertFalse(byId.getValue(2).playable)
        assertEquals("Coming soon", byId.getValue(3).coming)
        assertFalse(byId.getValue(3).playable)
        // Out today is out.
        assertTrue(byId.getValue(4).playable)
    }

    // --- trailer ---

    private fun video(
        key: String, type: String = "Trailer", site: String = "YouTube",
        official: Boolean? = true, at: String? = "2020-01-01T00:00:00.000Z"
    ) = TmdbVideoDto(key = key, name = "Video $key", site = site, type = type, official = official, publishedAt = at)

    @Test fun officialTrailerBeatsANewerUnofficialOne() {
        val pick = DetailExtrasPolicy.trailer(
            listOf(
                video("new-unofficial", official = false, at = "2024-01-01T00:00:00.000Z"),
                video("old-official", official = true, at = "2010-01-01T00:00:00.000Z")
            )
        )
        assertEquals("old-official", pick?.key)
    }

    @Test fun newestTrailerWinsAmongEquals() {
        val pick = DetailExtrasPolicy.trailer(
            listOf(
                video("a", at = "2019-01-01T00:00:00.000Z"),
                video("b", at = "2022-01-01T00:00:00.000Z"),
                video("c", at = "2021-01-01T00:00:00.000Z")
            )
        )
        assertEquals("b", pick?.key)
        assertEquals("Video b", pick?.name)
    }

    @Test fun trailerBeatsTeaserAndTeaserIsTheFallback() {
        val both = listOf(video("tease", type = "Teaser"), video("trail", official = false))
        assertEquals("trail", DetailExtrasPolicy.trailer(both)?.key)
        assertEquals("tease", DetailExtrasPolicy.trailer(listOf(video("tease", type = "Teaser")))?.key)
    }

    @Test fun noYouTubeTrailerOrTeaserMeansNone() {
        assertNull(DetailExtrasPolicy.trailer(emptyList()))
        assertNull(
            DetailExtrasPolicy.trailer(
                listOf(
                    video("vimeo", site = "Vimeo"),
                    video("clip", type = "Clip"),
                    video("featurette", type = "Featurette"),
                    video("", type = "Trailer")
                )
            )
        )
    }

    // --- cast ---

    private fun cast(order: Int?, name: String? = "Actor $order", profile: String? = "/a$order.jpg") =
        TmdbCastDto(id = order ?: 0, name = name, character = "Role $order", profilePath = profile, order = order)

    @Test fun castIsCappedAtTwelveInOrder() {
        val result = DetailExtrasPolicy.cast((20 downTo 0).map { cast(it) })
        assertEquals(12, result.size)
        assertEquals((0..11).map { "Actor $it" }, result.map { it.name })
    }

    @Test fun castKeepsNameCharacterAndPhoto() {
        val member = DetailExtrasPolicy.cast(listOf(cast(0))).single()
        assertEquals("Actor 0", member.name)
        assertEquals("Role 0", member.character)
        assertEquals("/a0.jpg", member.profilePath)
    }

    @Test fun castWithoutPhotoGetsInitials() {
        val member = DetailExtrasPolicy.cast(listOf(cast(0, name = "Christian Bale", profile = null))).single()
        assertNull(member.profilePath)
        assertEquals("CB", member.initials)
        assertEquals("M", DetailExtrasPolicy.initials("madonna"))
        assertEquals("AZ", DetailExtrasPolicy.initials("Anna Maria Zed"))
        assertEquals("", DetailExtrasPolicy.initials("  "))
    }

    @Test fun castWithoutNameOrOrderIsHandled() {
        val result = DetailExtrasPolicy.cast(listOf(cast(null, name = "No Order"), cast(1, name = " "), cast(0)))
        assertEquals(listOf("Actor 0", "No Order"), result.map { it.name })
    }

    // --- recommendations ---

    private fun rec(id: Int, poster: String? = "/r$id.jpg", title: String? = "Rec $id") =
        TmdbRelatedDto(id = id, title = title, posterPath = poster, voteAverage = 7.5, releaseDate = "2010-07-16")

    @Test fun recommendationsDropNoPosterAndTheCurrentTitle() {
        val result = DetailExtrasPolicy.recommendations(
            listOf(rec(1), rec(2, poster = null), rec(3, poster = ""), rec(99), rec(4)), currentId = 99
        )
        assertEquals(listOf(1, 4), result.map { it.id })
    }

    @Test fun recommendationsAreCappedAtTwentyAndDeduplicated() {
        val result = DetailExtrasPolicy.recommendations((1..40).map { rec(it) } + rec(1), currentId = 0)
        assertEquals(20, result.size)
        assertEquals((1..20).toList(), result.map { it.id })
    }

    @Test fun showsUseNameAndFirstAirYear() {
        val show = TmdbRelatedDto(id = 5, name = "A Show", posterPath = "/s.jpg", firstAirDate = "2013-01-20")
        val item = DetailExtrasPolicy.recommendations(listOf(show), 0).single()
        assertEquals("A Show", item.title)
        assertEquals("2013", item.year)
    }

    @Test fun similarIsAskedForOnlyWhenRecommendationsAreEmpty() {
        assertTrue(DetailExtrasPolicy.needsSimilarFallback(null))
        assertTrue(DetailExtrasPolicy.needsSimilarFallback(emptyList()))
        assertFalse(DetailExtrasPolicy.needsSimilarFallback(listOf(rec(1))))
        // Non-empty but all filtered out later: no second call.
        assertFalse(DetailExtrasPolicy.needsSimilarFallback(listOf(rec(1, poster = null))))
    }

    // --- repository: fallback and session cache ---

    private class FakeApi(
        var recommendations: List<TmdbRelatedDto>,
        val similar: List<TmdbRelatedDto> = emptyList(),
        val collectionId: Int? = null,
        val parts: List<TmdbCollectionPartDto> = emptyList()
    ) : TmdbExtrasApi {
        var extrasCalls = 0
        var similarCalls = 0
        var collectionCalls = 0

        override suspend fun getMovieExtras(movieId: Int, append: String): TmdbExtrasDto {
            extrasCalls++
            assertEquals("credits,videos,recommendations", append)
            return TmdbExtrasDto(
                id = movieId,
                belongsToCollection = collectionId?.let { TmdbCollectionRefDto(it) },
                recommendations = TmdbRelatedPageDto(recommendations)
            )
        }

        override suspend fun getTvExtras(tvId: Int, append: String): TmdbExtrasDto = getMovieExtras(tvId, append)

        override suspend fun getCollection(collectionId: Int): TmdbCollectionDto {
            collectionCalls++
            return TmdbCollectionDto(collectionId, parts)
        }

        override suspend fun getMovieSimilar(movieId: Int): TmdbRelatedPageDto {
            similarCalls++
            return TmdbRelatedPageDto(similar)
        }

        override suspend fun getTvSimilar(tvId: Int): TmdbRelatedPageDto = getMovieSimilar(tvId)
    }

    @Test fun repositoryFallsBackToSimilarOnceAndCachesPerId() = runTest {
        val api = FakeApi(recommendations = emptyList(), similar = listOf(rec(7)))
        val repo = DetailExtrasRepository(api) { today }
        assertEquals(listOf(7), repo.movie(1).similar.map { it.id })
        repo.movie(1)
        assertEquals(1, api.extrasCalls)
        assertEquals(1, api.similarCalls)
        repo.movie(2)
        assertEquals(2, api.extrasCalls)
    }

    @Test fun repositorySkipsSimilarWhenRecommendationsExist() = runTest {
        val api = FakeApi(recommendations = listOf(rec(3)), similar = listOf(rec(7)))
        val repo = DetailExtrasRepository(api) { today }
        assertEquals(listOf(3), repo.tv(1).similar.map { it.id })
        assertEquals(0, api.similarCalls)
    }

    @Test fun repositoryLoadsTheSagaOncePerCollection() = runTest {
        val api = FakeApi(
            recommendations = emptyList(), collectionId = 263,
            parts = listOf(part(155, "2008-07-16"), part(272, "2005-06-10"), part(49026, "2012-07-17"))
        )
        val repo = DetailExtrasRepository(api) { today }
        assertEquals(263, repo.movie(155).collectionId)
        assertEquals(listOf(272, 155, 49026), repo.saga(263, 155).map { it.id })
        assertEquals(listOf(false, true, false), repo.saga(263, 155).map { it.current })
        // Another film of the same saga: cached parts, its own "current".
        assertEquals(listOf(true, false, false), repo.saga(263, 272).map { it.current })
        assertEquals(1, api.collectionCalls)
    }
}
