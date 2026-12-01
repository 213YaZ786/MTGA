package com.mtga.app.feature.timeline

import com.mtga.app.core.model.Post

/** NetNewsWire's ReadFilterType: a feed's default when the table holds nothing for it. */
internal enum class ReadFilterType { None, Read, AlwaysRead }

/** MTGA has one default for every feed: off. */
internal val defaultReadFilterType = ReadFilterType.None

/**
 * The per feed "Hide read" choice, as NetNewsWire keeps its read filter per sidebar item: a table feed to Boolean, a
 * default when the feed is absent. The key (sidebarItemID) is the feed shown, "" for All.
 * https://raw.githubusercontent.com/Ranchero-Software/NetNewsWire/main/Modules/Account/Sources/Account/SidebarItem.swift#readFiltered
 * not ported: the SidebarItem protocol itself (id, unread count, feed tree)
 */
internal fun readFiltered(readFilterEnabledTable: Map<String, Boolean>, sidebarItemID: String?): Boolean {
    if (defaultReadFilterType == ReadFilterType.AlwaysRead) {
        return true
    }
    val readFilterEnabled = sidebarItemID?.let { readFilterEnabledTable[it] }
    return readFilterEnabled ?: (defaultReadFilterType == ReadFilterType.Read)
}

/** The posts left once the ones read in the snapshot go: a post marked after it stays until a new one is taken. */
internal fun withoutRead(posts: List<Post>, readSnapshot: Set<String>): List<Post> =
    posts.filterNot { it.id in readSnapshot }
