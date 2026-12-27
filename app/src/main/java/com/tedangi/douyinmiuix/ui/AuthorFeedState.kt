package com.tedangi.douyinmiuix.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tedangi.douyinmiuix.data.AuthorProfile
import com.tedangi.douyinmiuix.data.DouyinWebSigner
import com.tedangi.douyinmiuix.data.FeedPage
import com.tedangi.douyinmiuix.data.FeedVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared state for the author profile page and that author's video feed.
 * A single instance is kept by AppRoot while the author flow is open so that
 * moving between the grid and the vertical video pager does not re-fetch.
 */
internal class AuthorFeedState(
    private val signer: DouyinWebSigner,
    private val scope: CoroutineScope,
    val secUid: String,
    val initialNickname: String,
    val initialAvatarUrl: String,
) {
    var profile by mutableStateOf<AuthorProfile?>(null)
        private set
    var videos by mutableStateOf<List<FeedVideo>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var isLoadingInitial by mutableStateOf(true)
        private set
    var isLoadingMore by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var generation by mutableStateOf(0)
        private set
    var initialLoadComplete by mutableStateOf(false)
        private set

    private var nextCursor = 0L
    private var loadJob: Job? = null
    private var loadSequence = 0

    fun loadInitial() {
        loadJob?.cancel()
        val sequence = ++loadSequence
        isLoadingInitial = true
        isLoadingMore = false
        errorMessage = null
        initialLoadComplete = false
        loadJob = scope.launch {
            try {
                Log.d(TAG, "loadInitial start seq=$sequence secUid=$secUid")
                val firstPage = signer.fetchAuthorPosts(secUid, 0L)
                Log.d(
                    TAG,
                    "posts seq=$sequence count=${firstPage.videos.size} hasMore=${firstPage.hasMore} next=${firstPage.nextCursor}",
                )
                if (sequence != loadSequence) return@launch
                videos = emptyList()
                nextCursor = 0L
                hasMore = false
                appendPage(firstPage)

                var skipped = 0
                while (videos.isEmpty() && hasMore && sequence == loadSequence && skipped < MAX_SKIP_PAGES) {
                    val cursorBefore = nextCursor
                    val page = signer.fetchAuthorPosts(secUid, cursorBefore)
                    if (sequence != loadSequence) return@launch
                    appendPage(page)
                    if (page.videos.isEmpty() && nextCursor <= cursorBefore) {
                        hasMore = false
                        break
                    }
                    skipped++
                }
                if (sequence != loadSequence) return@launch
                isLoadingInitial = false
                generation++

                val loadedProfile = withTimeoutOrNull(PROFILE_TIMEOUT_MS) {
                    runCatching { signer.fetchProfile(secUid) }.getOrNull()
                }
                Log.d(
                    TAG,
                    "profile seq=$sequence loaded=${loadedProfile != null} videos=${videos.size}",
                )
                if (sequence != loadSequence) return@launch
                profile = loadedProfile
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "loadInitial failed seq=$sequence", e)
                if (sequence == loadSequence) {
                    errorMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "加载作者作品失败，请稍后重试"
                }
            } finally {
                if (sequence == loadSequence) {
                    isLoadingInitial = false
                    initialLoadComplete = true
                    Log.d(TAG, "loadInitial end seq=$sequence")
                }
            }
        }
    }

    fun loadMore() {
        if (isLoadingMore || isLoadingInitial || !hasMore || nextCursor <= 0L) return
        val sequence = loadSequence
        isLoadingMore = true
        errorMessage = null
        loadJob = scope.launch {
            try {
                var pages = 0
                var foundVideos = false
                while (!foundVideos && hasMore && nextCursor > 0L && pages < MAX_SKIP_PAGES && sequence == loadSequence) {
                    val cursorBefore = nextCursor
                    val page = signer.fetchAuthorPosts(secUid, cursorBefore)
                    if (sequence != loadSequence) return@launch
                    val before = videos.size
                    appendPage(page)
                    foundVideos = videos.size > before
                    if (page.videos.isEmpty() && nextCursor <= cursorBefore) {
                        hasMore = false
                        break
                    }
                    pages++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sequence == loadSequence) {
                    errorMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "加载更多视频失败，请稍后重试"
                }
            } finally {
                if (sequence == loadSequence) {
                    isLoadingMore = false
                }
            }
        }
    }

    fun retry() {
        if (videos.isEmpty()) {
            loadInitial()
        } else {
            loadMore()
        }
    }

    fun applyLike(videoId: String, isLiked: Boolean) {
        videos = videos.applyingLike(videoId, isLiked)
    }

    fun incrementCommentCount(videoId: String) {
        videos = videos.incrementingCommentCount(videoId)
    }

    fun dispose() {
        loadSequence++
        loadJob?.cancel()
        Log.d(TAG, "dispose seq=$loadSequence")
    }

    private fun appendPage(page: FeedPage) {
        val existing = videos.mapTo(HashSet()) { it.id }
        val appended = page.videos.filter { existing.add(it.id) }
        if (appended.isNotEmpty()) {
            videos = videos + appended
        }
        nextCursor = page.nextCursor
        hasMore = page.hasMore && page.nextCursor > 0L
    }

    private companion object {
        const val TAG = "AuthorFeedState"
        const val MAX_SKIP_PAGES = 3
        const val PROFILE_TIMEOUT_MS = 8_000L
    }
}
