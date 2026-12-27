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

internal class SearchState(
    private val signer: DouyinWebSigner,
    private val scope: CoroutineScope,
) {
    var query by mutableStateOf("")
        private set
    var videos by mutableStateOf<List<FeedVideo>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var total by mutableStateOf(0L)
        private set
    var isLoadingInitial by mutableStateOf(false)
        private set
    var isLoadingMore by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var hasSearched by mutableStateOf(false)
        private set
    var generation by mutableStateOf(0)
        private set

    private var nextOffset = 0
    private var searchId = ""
    private var loadJob: Job? = null
    private var sequence = 0

    fun search(rawQuery: String) {
        val keyword = rawQuery.trim()
        if (keyword.isEmpty()) return
        loadJob?.cancel()
        val current = ++sequence
        query = keyword
        videos = emptyList()
        hasMore = false
        total = 0L
        errorMessage = null
        hasSearched = true
        isLoadingInitial = true
        isLoadingMore = false
        nextOffset = 0
        searchId = ""
        generation++
        loadJob = scope.launch {
            try {
                val page = signer.fetchSearchVideos(
                    keyword = keyword,
                    offset = 0,
                    count = SEARCH_PAGE_SIZE,
                    searchId = "",
                )
                if (current != sequence) return@launch
                videos = page.videos
                hasMore = page.hasMore && page.nextOffset > 0
                nextOffset = page.nextOffset
                searchId = page.searchId
                total = maxOf(page.total, page.videos.size.toLong())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == sequence) {
                    errorMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "搜索视频失败，请稍后重试"
                }
            } finally {
                if (current == sequence) {
                    isLoadingInitial = false
                }
            }
        }
    }

    fun loadMore() {
        if (isLoadingInitial || isLoadingMore || !hasMore) return
        val keyword = query
        if (keyword.isBlank()) return
        val current = sequence
        val offsetBefore = nextOffset
        isLoadingMore = true
        errorMessage = null
        loadJob = scope.launch {
            try {
                val page = signer.fetchSearchVideos(
                    keyword = keyword,
                    offset = nextOffset,
                    count = SEARCH_PAGE_SIZE,
                    searchId = searchId,
                )
                if (current != sequence) return@launch
                val existing = videos.mapTo(HashSet()) { it.id }
                val appended = page.videos.filter { existing.add(it.id) }
                if (appended.isNotEmpty()) {
                    videos = videos + appended
                }
                nextOffset = page.nextOffset
                if (page.searchId.isNotBlank()) {
                    searchId = page.searchId
                }
                hasMore = page.hasMore && page.nextOffset > offsetBefore
                total = maxOf(total, maxOf(page.total, videos.size.toLong()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == sequence) {
                    errorMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "加载更多视频失败，请稍后重试"
                }
            } finally {
                if (current == sequence) {
                    isLoadingMore = false
                }
            }
        }
    }

    fun retry() {
        if (videos.isEmpty()) {
            if (query.isNotBlank()) {
                search(query)
            }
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
        sequence++
        loadJob?.cancel()
        loadJob = null
    }

    private companion object {
        const val SEARCH_PAGE_SIZE = 20
    }
}
