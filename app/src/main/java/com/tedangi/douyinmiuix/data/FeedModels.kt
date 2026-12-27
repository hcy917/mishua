package com.tedangi.douyinmiuix.data

import java.util.Locale

data class FeedVideo(
    val id: String,
    val description: String,
    val author: String,
    val avatarUrl: String,
    val videoUrl: String,
    val coverUrl: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val diggCount: Long,
    val commentCount: Long,
    val shareCount: Long,
    val musicTitle: String,
    val authorSecUid: String = "",
    val authorUid: String = "",
    val awemeType: Int = 0,
    val isLiked: Boolean = false,
) {
    val isPortrait: Boolean
        get() = height > 0 && width > 0 && height > width

    fun formatCount(count: Long): String = formatCountValue(count)
}

fun formatCount(count: Long): String = formatCountValue(count)

private fun formatCountValue(count: Long): String {
    return when {
        count >= 1_000_000_000L -> compact(count, 1_000_000_000.0, "亿")
        count >= 100_000_000L -> compact(count, 100_000_000.0, "亿")
        count >= 10_000L -> compact(count, 10_000.0, "万")
        else -> count.toString()
    }
}

data class FeedPage(
    val videos: List<FeedVideo>,
    val hasMore: Boolean,
    val nextCursor: Long = 0L,
)

data class SearchPage(
    val videos: List<FeedVideo>,
    val hasMore: Boolean,
    val nextOffset: Int = 0,
    val searchId: String = "",
    val total: Long = 0L,
)

data class AuthorProfile(
    val uid: String,
    val secUid: String,
    val nickname: String,
    val signature: String,
    val avatarUrl: String,
    val followerCount: Long,
    val followingCount: Long,
    val awemeCount: Long,
    val totalFavorited: Long,
)

data class FeedComment(
    val cid: String,
    val text: String,
    val createTimeSeconds: Long,
    val diggCount: Long,
    val replyCount: Long,
    val isLiked: Boolean,
    val authorNickname: String,
    val authorAvatarUrl: String,
    val authorSecUid: String,
    val authorUid: String,
    val replyPreview: FeedComment? = null,
)

data class CommentPage(
    val comments: List<FeedComment>,
    val cursor: Long,
    val hasMore: Boolean,
    val total: Long,
)

data class LikeResult(
    val isLiked: Boolean,
)

class FeedException(message: String) : Exception(message)

private fun compact(count: Long, unit: Double, suffix: String): String {
    val value = count / unit
    return if (value >= 100 || value == value.toLong().toDouble()) {
        "${value.toLong()}$suffix"
    } else {
        String.format(Locale.US, "%.1f%s", value, suffix)
    }
}
