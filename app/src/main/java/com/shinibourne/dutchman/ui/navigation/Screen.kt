package com.shinibourne.dutchman.ui.navigation

import com.shinibourne.dutchman.data.cast.MiniBarPolicy
import com.shinibourne.dutchman.data.search.SearchFilter
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed class Screen(val route: String) {
    data object Home : Screen("home")

    data object Settings : Screen("settings")

    data object Licences : Screen("licences")

    /** [filter] picks the chip that is selected on entry. */
    data object Search : Screen("search?filter={filter}") {
        fun createRoute(filter: SearchFilter = SearchFilter.ALL) = "search?filter=${filter.routeValue}"
    }

    /** On the detail routes: `play=true` acts as if Play was pressed once the page has loaded ("Set sail"). */
    data object MovieDetail : Screen("movie_detail/{movieId}?play={play}") {
        fun createRoute(movieId: Int, play: Boolean = false) = "movie_detail/$movieId?play=$play"
    }

    data object TvDetail : Screen("tv_detail/{tvId}?play={play}") {
        fun createRoute(tvId: Int, play: Boolean = false) = "tv_detail/$tvId?play=$play"
    }

    data object AnimeDetail : Screen("anime_detail/{anilistId}?play={play}") {
        fun createRoute(anilistId: Int, play: Boolean = false) = "anime_detail/$anilistId?play=$play"
    }

    /** The cast remote on its own: opened from the mini casting bar. */
    data object CastRemote : Screen(MiniBarPolicy.CAST_REMOTE_ROUTE)

    data object Player : Screen("player/{streamUrl}") {
        fun createRoute(streamUrl: String): String {
            val encodedUrl = URLEncoder.encode(streamUrl, StandardCharsets.UTF_8.name())
            return "player/$encodedUrl"
        }

        fun decodeUrl(encodedUrl: String): String {
            return URLDecoder.decode(encodedUrl, StandardCharsets.UTF_8.name())
        }
    }
}
