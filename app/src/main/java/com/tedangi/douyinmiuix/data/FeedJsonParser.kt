package com.tedangi.douyinmiuix.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object FeedJsonParser {
    fun parse(payload: String): FeedPage {
        val root = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            throw FeedException("推荐数据格式异常")
        }

        root.optString("error").takeIf { it.isNotBlank() }?.let { throw FeedException(it) }

        val status = root.optInt("status", 0)
        if (status != 0) {
            val message = if (status == 8) {
                "抖音签名校验未通过，请稍后重试"
            } else {
                "抖音接口返回状态码 $status"
            }
            throw FeedException(message)
        }

        val array = root.optJSONArray("videos") ?: throw FeedException("推荐数据缺少视频列表")
        val videos = ArrayList<FeedVideo>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            parseVideo(item)?.let { videos += it }
        }

        val hasMore = root.optBoolean("hasMore", false)
        val nextCursor = root.optLong("nextCursor", 0L)
        return FeedPage(videos = videos, hasMore = hasMore, nextCursor = nextCursor)
    }

    /**
     * Parses the compact payload built by DouyinWebSigner's video search script.
     * Search itself requires a logged-in Douyin web session.
     */
    fun parseSearch(payload: String): SearchPage {
        val root = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            throw FeedException("搜索数据格式异常")
        }

        root.optString("error").takeIf { it.isNotBlank() }?.let { throw FeedException(it) }

        val status = root.optInt("status", 0)
        if (status != 0) {
            val message = when (status) {
                2483 -> "搜索需要登录，请先登录抖音账号"
                else -> root.optString("error").takeIf { it.isNotBlank() }
                    ?: "抖音搜索失败（状态码 $status）"
            }
            throw FeedException(message)
        }
        if (root.optBoolean("verifyRequired", false)) {
            throw FeedException("抖音搜索要求完成验证，请稍后重试")
        }

        val array = root.optJSONArray("videos") ?: JSONArray()
        val videos = ArrayList<FeedVideo>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            parseVideo(item)?.let { videos += it }
        }

        return SearchPage(
            videos = videos,
            hasMore = root.optBoolean("hasMore", false),
            nextOffset = root.optInt("nextOffset", 0),
            searchId = root.optString("searchId"),
            total = root.optLong("total", 0L),
        )
    }

    private fun parseVideo(item: JSONObject): FeedVideo? {
        val id = item.optString("id").takeIf { it.isNotBlank() } ?: return null
        val videoUrl = item.optString("videoUrl").takeIf { it.startsWith("https://") } ?: return null
        val coverUrl = item.optString("coverUrl").takeIf { it.startsWith("https://") }.orEmpty()
        val avatarUrl = item.optString("avatarUrl").takeIf { it.startsWith("https://") }.orEmpty()
        return FeedVideo(
            id = id,
            description = item.optString("desc"),
            author = item.optString("author"),
            avatarUrl = avatarUrl,
            videoUrl = videoUrl,
            coverUrl = coverUrl,
            durationMs = item.optLong("durationMs", 0L),
            width = item.optInt("width", 0),
            height = item.optInt("height", 0),
            diggCount = item.optLong("digg", 0L),
            commentCount = item.optLong("comment", 0L),
            shareCount = item.optLong("share", 0L),
            musicTitle = item.optString("music"),
            authorSecUid = item.optString("authorSecUid"),
            authorUid = item.optString("authorUid"),
            awemeType = item.optInt("awemeType", 0),
            isLiked = item.optBoolean("isLiked", false),
        )
    }

    /**
     * Parses a raw response from /aweme/v1/web/user/profile/self/ or
     * /aweme/v1/web/user/profile/other/. Returns null when the user is not logged in
     * (or when the response contains no user).
     */
    fun parseProfileResponse(payload: String): AuthorProfile? {
        val root = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            throw FeedException("用户资料格式异常")
        }

        val status = root.optInt("status_code", root.optInt("status", 0))
        if (status == 8) return null
        if (status != 0) {
            throw FeedException(root.optString("status_msg").takeIf { it.isNotBlank() }
                ?: "抖音接口返回状态码 $status")
        }

        val user = root.optJSONObject("user") ?: return null
        val uid = user.optString("uid")
        val secUid = user.optString("sec_uid")
        if (uid.isBlank() && secUid.isBlank()) return null

        return AuthorProfile(
            uid = uid,
            secUid = secUid,
            nickname = user.optString("nickname"),
            signature = user.optString("signature"),
            avatarUrl = firstUrl(user.optJSONObject("avatar_larger"))
                .ifBlank { firstUrl(user.optJSONObject("avatar_thumb")) },
            followerCount = user.optLong("follower_count", 0L),
            followingCount = user.optLong("following_count", 0L),
            awemeCount = user.optLong("aweme_count", 0L),
            totalFavorited = user.optLong("total_favorited", 0L),
        )
    }

    private fun parseComment(item: JSONObject, allowPreview: Boolean): FeedComment? {
        val cid = item.optString("cid").takeIf { it.isNotBlank() } ?: return null
        val preview = if (allowPreview) {
            item.optJSONObject("replyPreview")?.let { parseComment(it, allowPreview = false) }
        } else {
            null
        }
        return FeedComment(
            cid = cid,
            text = item.optString("text"),
            createTimeSeconds = item.optLong("createTime", 0L),
            diggCount = item.optLong("diggCount", 0L),
            replyCount = item.optLong("replyCount", 0L),
            isLiked = item.optBoolean("isLiked", false),
            authorNickname = item.optString("author"),
            authorAvatarUrl = item.optString("avatarUrl")
                .takeIf { it.startsWith("https://") }.orEmpty(),
            authorSecUid = item.optString("authorSecUid"),
            authorUid = item.optString("authorUid"),
            replyPreview = preview,
        )
    }

    fun parseComments(payload: String): CommentPage {
        val root = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            throw FeedException("评论数据格式异常")
        }

        val status = root.optInt("status", 0)
        if (status != 0) {
            throw FeedException(
                root.optString("error").takeIf { it.isNotBlank() }
                    ?: "评论加载失败（$status）",
            )
        }

        val array = root.optJSONArray("comments") ?: throw FeedException("评论数据缺少列表")
        val comments = ArrayList<FeedComment>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            parseComment(item, allowPreview = true)?.let { comments += it }
        }

        return CommentPage(
            comments = comments,
            cursor = root.optLong("cursor", 0L),
            hasMore = root.optBoolean("hasMore", false),
            total = root.optLong("total", 0L),
        )
    }

    fun parseLike(payload: String): LikeResult {
        val root = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            throw FeedException("点赞响应格式异常")
        }

        val status = root.optInt("status_code", 0)
        if (status != 0) {
            throw FeedException(root.optString("status_msg").takeIf { it.isNotBlank() }
                ?: "点赞失败（$status）")
        }
        if (!root.has("is_digg")) {
            throw FeedException("点赞失败，请稍后重试")
        }
        return LikeResult(isLiked = root.optBoolean("is_digg", false))
    }

    /** Returns the new comment id. */
    fun parsePublish(payload: String): String {
        val root = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            throw FeedException("评论发布响应格式异常")
        }

        val status = root.optInt("status_code", 0)
        if (status != 0) {
            throw FeedException(root.optString("status_msg").takeIf { it.isNotBlank() }
                ?: "评论发布失败（$status）")
        }
        val comment = root.optJSONObject("comment")
        val cid = comment?.optString("cid").orEmpty()
        if (cid.isBlank()) {
            throw FeedException("评论发布失败，请稍后重试")
        }
        return cid
    }

    private fun firstUrl(obj: JSONObject?): String {
        if (obj == null) return ""
        val list = obj.optJSONArray("url_list") ?: return ""
        for (i in 0 until list.length()) {
            val value = list.optString(i)
            if (value.startsWith("https://")) return value
        }
        return ""
    }
}
