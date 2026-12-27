package com.tedangi.douyinmiuix.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tedangi.douyinmiuix.data.DouyinWebSigner
import com.tedangi.douyinmiuix.data.FeedVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class FeedUiState(
    private val signer: DouyinWebSigner,
    private val scope: CoroutineScope,
) {
    var videos by mutableStateOf<List<FeedVideo>>(emptyList())
        private set

    var hasMore by mutableStateOf(false)
        private set

    var isInitialLoading by mutableStateOf(true)
        private set

    var isRefreshing by mutableStateOf(false)
        private set

    var isLoadingMore by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** Increments after a successful full reload so the pager can return to the first video. */
    var generation by mutableStateOf(0)
        private set

    private var nextRefreshIndex = 1
    private var loadJob: Job? = null
    private var loadSequence = 0
    private var lastRequestWasReset = true

    fun loadInitial() {
        load(reset = true, initial = true)
    }

    fun refresh() {
        load(reset = true, initial = videos.isEmpty())
    }

    fun retry() {
        load(reset = lastRequestWasReset, initial = videos.isEmpty())
    }

    fun loadMore() {
        load(reset = false, initial = false)
    }

    private fun load(reset: Boolean, initial: Boolean) {
        if (!reset) {
            if (isLoadingMore || isInitialLoading || isRefreshing || !hasMore || loadJob?.isActive == true) {
                return
            }
        } else {
            loadJob?.cancel()
        }

        val sequence = ++loadSequence
        lastRequestWasReset = reset
        errorMessage = null

        if (reset) {
            if (initial) isInitialLoading = true else isRefreshing = true
        } else {
            isLoadingMore = true
        }

        loadJob = scope.launch {
            try {
                val page = signer.fetchFeed(nextRefreshIndex++)
                if (sequence != loadSequence) return@launch

                if (reset) {
                    videos = page.videos
                    hasMore = page.hasMore
                    generation++
                } else {
                    val existingIds = videos.mapTo(HashSet()) { it.id }
                    val appended = page.videos.filter { existingIds.add(it.id) }
                    videos = videos + appended
                    hasMore = page.hasMore
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sequence == loadSequence) {
                    errorMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "获取推荐失败，请稍后重试"
                }
            } finally {
                if (sequence == loadSequence) {
                    isInitialLoading = false
                    isRefreshing = false
                    isLoadingMore = false
                }
            }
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
    }
}
