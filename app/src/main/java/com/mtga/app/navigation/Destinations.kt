package com.mtga.app.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import com.mtga.app.ui.icon.MtgaIcons

/** The tabs, in dock order. */
enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    TIMELINE("timeline", "Home", MtgaIcons.Home),
    ACCOUNTS("accounts", "Accounts", MtgaIcons.Person),
    SETTINGS("settings", "Settings", MtgaIcons.Settings)
}

/** Destinations pushed on top, not part of the bar. */
object Routes {
    /** The three tabs, hosted together in one pager. */
    const val MAIN = "main"
    const val DIAGNOSTICS = "diagnostics"
    const val FEED_PATTERN = "feed/{handle}"
    const val DEBUG_LOG = "debuglog"
    const val SEARCH = "search"

    /** Search with a query already typed (q) or limited to an account's posts (author), both optional, as POST_PATTERN has its from. */
    const val SEARCH_PATTERN = "search?q={q}&author={author}"
    const val SAVED_MEDIA = "savedmedia"
    const val FOLDERS = "folders"

    const val POST_PATTERN = "post/{id}?from={from}"

    fun feed(handle: String): String = "feed/$handle"

    // Written as post below is, with its optional argument: https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/navigation/Destinations.kt#post
    /** Search opened on [from], a tag with its # or $, which the route carries percent encoded. */
    fun search(from: String?): String =
        if (from.isNullOrBlank()) "search" else "search?q=${android.net.Uri.encode(from)}"

    /**
     * Search limited to [name]'s posts (requests.md point 94), Bluesky's ProfileSearch route with its fixed author.
     * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/screens/Profile/ProfileSearch.tsx#ProfileSearchScreen
     * not ported: ProfileSearchScreen (in app/src/main/java/com/mtga/app/feature/search/SearchScreen.kt#SearchScreen)
     */
    fun profileSearch(name: String): String = "search?author=${android.net.Uri.encode(name)}"

    /** [from] is the account whose cache holds the post, a lookup hint. */
    fun post(id: String, from: String?): String =
        if (from.isNullOrBlank()) "post/$id" else "post/$id?from=$from"

    val diagnosticsIcon: ImageVector = MtgaIcons.Pulse
}
