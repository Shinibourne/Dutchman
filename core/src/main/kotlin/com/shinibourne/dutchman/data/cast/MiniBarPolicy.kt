package com.shinibourne.dutchman.data.cast

/** Where the mini casting bar shows. */
object MiniBarPolicy {
    /** The remote lives in the player screen and in its own route; the bar would repeat it there. */
    fun remoteOnScreen(route: String?): Boolean =
        route != null && (route.startsWith("player/") || route == CAST_REMOTE_ROUTE)

    /** Only while the TV is playing, on any screen except the remote. Unknown route (no screen yet): hidden. */
    fun visible(casting: Boolean, route: String?): Boolean =
        casting && route != null && !remoteOnScreen(route)

    const val HEIGHT_DP = 64

    /** Bottom padding that scrolling content needs while the bar shows. */
    fun contentPaddingDp(visible: Boolean): Int = if (visible) HEIGHT_DP else 0

    const val CAST_REMOTE_ROUTE = "cast_remote"
}
