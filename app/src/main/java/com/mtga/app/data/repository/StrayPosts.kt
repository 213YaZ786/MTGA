package com.mtga.app.data.repository

import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import kotlin.Double.Companion.NEGATIVE_INFINITY
import kotlin.Double.Companion.NaN
import kotlin.Double.Companion.POSITIVE_INFINITY

/**
 * Old posts a Nitter server mixes into an account's first page, apart from the ones that follow each other: on
 * 2026-12-27 a feed held 53 posts of three days, then 99 of the years 2018 to 2025. Kept, they made the paging go on
 * below the oldest of them, past everything between.
 *
 * The account's own posts from the newest, the time between neighbours: the first gap over a minimum and past
 * the outer fence of the gaps above it, Q3 + 3 x IQR (https://www.itl.nist.gov/div898/handbook/prc/section1/prc16.htm),
 * is the cut. A gap with too few own posts above it says nothing yet and is passed over. The minimums are
 * [MIN_GAP_MILLIS] and [MIN_ABOVE] to leave posts out, [PAGING_GAP_MILLIS] and [PAGING_ABOVE] to choose where paging
 * goes on, which hides nothing. Pure, tested.
 */
internal object StrayPosts {

    private const val MIN_ABOVE = 10
    private const val MIN_GAP_MILLIS = 30 * 24 * 60 * 60_000L

    /**
     * A hole the next page is asked from: on 2026-12-27 a server's page held 29 posts of two days, then three posts
     * 9, 24 and 11 days apart, and the paging went on seven weeks lower.
     */
    const val PAGING_GAP_MILLIS = 7 * 24 * 60 * 60_000L

    /**
     * The own posts above that hole, fewer than [MIN_ABOVE] as it hides nothing: the same day a page held five posts of
     * twenty minutes, then the years 2025 to 2021. Five is the smallest sample a box plot is drawn from
     * (https://www.nature.com/articles/nmeth.2813), counted here in posts: the gaps between them are four.
     */
    const val PAGING_ABOVE = 5

    /**
     * The own posts below the first gap over [minGapMillis] that stands apart, newest first; none when nothing does.
     * Own as the paging cursor has it, pins and reposts aside:
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/core/model/ArchiveCursor.kt#below
     */
    fun below(posts: List<Post>, minGapMillis: Long = MIN_GAP_MILLIS, minAbove: Int = MIN_ABOVE): List<Post> {
        val own = posts.asSequence()
            .filter { !it.isPinned && it.kind != PostKind.REPOST }
            .filter { it.publishedAtMillis > 0 }
            .sortedByDescending { it.publishedAtMillis }
            .toList()
        val dataset = own.zipWithNext { upper, lower -> (upper.publishedAtMillis - lower.publishedAtMillis).toDouble() }
        for (index in minAbove - 1 until dataset.size) {
            if (dataset[index] > minGapMillis && dataset[index] > outerFence(dataset.take(index))) return own.drop(index + 1)
        }
        return emptyList()
    }

    /** [posts] without the ones [below] the cut, in the same order; the same list when there is none. */
    fun leaveOut(posts: List<Post>, minGapMillis: Long = MIN_GAP_MILLIS, minAbove: Int = MIN_ABOVE): List<Post> {
        val below = below(posts, minGapMillis, minAbove).mapTo(HashSet()) { it.id }
        return if (below.isEmpty()) posts else posts.filterNot { it.id in below }
    }

    private fun outerFence(dataset: List<Double>): Double {
        val lower = computeInPlace(index = 1, scale = 4, *dataset.toDoubleArray())
        val upper = computeInPlace(index = 3, scale = 4, *dataset.toDoubleArray())
        return upper + 3 * (upper - lower)
    }

    /**
     * The [index]th [scale]-quantile of [dataset], reordered on the way. Guava, Apache-2.0:
     * https://raw.githubusercontent.com/google/guava/master/guava/src/com/google/common/math/Quantiles.java#computeInPlace
     * not ported: selectInPlace (platform: the array's own sort gives the order it looks for)
     */
    internal fun computeInPlace(index: Int, scale: Int, vararg dataset: Double): Double {
        require(dataset.isNotEmpty()) { "Cannot calculate quantiles of an empty dataset" }
        if (containsNaN(*dataset)) return NaN

        // Calculate the quotient and remainder in the integer division x = k * (N-1) / q, i.e.
        // index * (dataset.size - 1) / scale. If there is no remainder, we can just find the value
        // whose index in the sorted dataset equals the quotient; if there is a remainder, we
        // interpolate between that and the next value.
        val numerator = index.toLong() * (dataset.size - 1)
        val quotient = (numerator / scale).toInt()
        val remainder = (numerator - quotient.toLong() * scale).toInt()
        dataset.sort()
        return if (remainder == 0) {
            dataset[quotient]
        } else {
            interpolate(dataset[quotient], dataset[quotient + 1], remainder.toDouble(), scale.toDouble())
        }
    }

    // https://raw.githubusercontent.com/google/guava/master/guava/src/com/google/common/math/Quantiles.java#containsNaN
    private fun containsNaN(vararg dataset: Double): Boolean = dataset.any { it.isNaN() }

    /**
     * A value a fraction remainder / scale of the way between [lower] and [upper], [lower] being the smaller.
     * https://raw.githubusercontent.com/google/guava/master/guava/src/com/google/common/math/Quantiles.java#interpolate
     */
    private fun interpolate(lower: Double, upper: Double, remainder: Double, scale: Double): Double {
        if (lower == NEGATIVE_INFINITY) return if (upper == POSITIVE_INFINITY) NaN else NEGATIVE_INFINITY
        if (upper == POSITIVE_INFINITY) return POSITIVE_INFINITY
        val result = lower + (upper - lower) * remainder / scale
        if (result == POSITIVE_INFINITY) {
            // Both inputs are finite and lower <= upper, so overflow can only produce POSITIVE_INFINITY.
            return when {
                lower >= 0 -> lower + (upper - lower) * (remainder / scale)
                upper <= 0 -> upper - (upper - lower) * ((scale - remainder) / scale)
                else -> lower * ((scale - remainder) / scale) + upper * (remainder / scale)
            }
        }
        return result
    }
}
