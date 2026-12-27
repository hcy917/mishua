package com.tedangi.douyinmiuix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.tedangi.douyinmiuix.data.DouyinWebSigner

@Composable
internal fun AuthorVideosScreen(
    signer: DouyinWebSigner,
    state: AuthorFeedState,
    initialPage: Int,
    isLoggedIn: Boolean,
    onBack: () -> Unit,
    onOpenAuthor: () -> Unit,
    onLoginRequired: () -> Unit,
    onPageChanged: (Int) -> Unit,
) {
    BackHandler {
        onBack()
    }

    val authorName = state.profile?.nickname?.takeIf { it.isNotBlank() }
        ?: state.initialNickname.ifBlank { "作者视频" }
    // The public profile exposes the number of all posts, not a video-only count.
    val authorTotal = maxOf(
        state.profile?.awemeCount ?: 0L,
        state.videos.size.toLong(),
    ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    VideoPager(
        signer = signer,
        videos = state.videos,
        initialPage = initialPage,
        resetKey = 0,
        hasMore = state.hasMore,
        isLoadingMore = state.isLoadingMore,
        errorMessage = state.errorMessage,
        onLoadMore = state::loadMore,
        onRetry = state::retry,
        isAuthorMode = true,
        isLoggedIn = isLoggedIn,
        onLoginRequired = onLoginRequired,
        onOpenAuthor = { onOpenAuthor() },
        onLikeChange = state::applyLike,
        onCommentAdded = state::incrementCommentCount,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.68f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            ) {
                AppBackHeader(title = authorName, onBack = onBack)
            }
        },
        authorTotal = authorTotal,
        onPageChanged = onPageChanged,
    )
}
