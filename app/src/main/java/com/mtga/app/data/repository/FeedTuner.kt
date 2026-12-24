package com.mtga.app.data.repository

import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind

private typealias FeedTunerFn = (slices: List<Post>) -> List<Post>

/**
 * What one followed account shows on Home, its folders and in notifications, after the reader hid its reposts or its
 * replies (requests.md point 89). The cache and the account's own page keep every post, so a choice undone shows them
 * again without a request.
 */
// Bluesky's FeedTuner, its tuners as they are, over a Post: a post of ours is a slice of one item.
// https://raw.githubusercontent.com/bluesky-social/social-app/main/src/lib/api/feed-manip.ts#FeedTuner
// not ported: removeQuotePosts, removeOrphans, removeMutedThreads, dedupThreads, followedRepliesOnly, preferredLangOnly (point 89)
class FeedTuner(private val tunerFns: List<FeedTunerFn>) {

    // Bluesky's tune then drops the keys it has seen: here the same id twice is settled when the accounts are merged,
    // TimelineRepository's distinctKeepingPin.
    fun tune(feed: List<Post>): List<Post> {
        var slices = feed
        // run the custom tuners
        for (tunerFn in tunerFns) slices = tunerFn(slices)
        return slices
    }

    companion object {
        fun removeReplies(slices: List<Post>): List<Post> =
            slices.filterNot { slice -> slice.isReply && !slice.isRepost && !areSameAuthor(slice) }

        fun removeReposts(slices: List<Post>): List<Post> = slices.filterNot { slice -> slice.isRepost }

        /** The tuners the account [handle] asks for, among the [followed] ones; none when it hides nothing. */
        fun of(followed: List<FollowedAccount>, handle: String): FeedTuner {
            val account = followed.firstOrNull { it.handle.equals(handle, ignoreCase = true) }
            val tunerFns = mutableListOf<FeedTunerFn>()
            if (account?.hideReposts == true) tunerFns += ::removeReposts
            if (account?.hideReplies == true) tunerFns += ::removeReplies
            return FeedTuner(tunerFns)
        }
    }
}

private val Post.isReply: Boolean get() = kind == PostKind.REPLY
private val Post.isRepost: Boolean get() = kind == PostKind.REPOST

// https://raw.githubusercontent.com/bluesky-social/social-app/main/src/lib/api/feed-manip.ts#areSameAuthor
// X names the one account replied to, the parent's: an author's own thread stays, as does a reply whose parent no source names.
private fun areSameAuthor(slice: Post): Boolean {
    val parentAuthor = slice.relatedHandle
    return !(parentAuthor != null && !parentAuthor.equals(slice.authorHandle, ignoreCase = true))
}
