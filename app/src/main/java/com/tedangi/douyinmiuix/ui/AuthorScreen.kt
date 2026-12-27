package com.tedangi.douyinmiuix.ui

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.tedangi.douyinmiuix.data.AuthorProfile
import com.tedangi.douyinmiuix.data.FeedVideo
import com.tedangi.douyinmiuix.data.formatCount
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.MoreCircle
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
internal fun AuthorScreen(
    state: AuthorFeedState,
    onBack: () -> Unit,
    onOpenVideo: (Int) -> Unit,
) {
    BackHandler {
        onBack()
    }

    Log.d(
        "AuthorScreen",
        "compose loading=${state.isLoadingInitial} videos=${state.videos.size} profile=${state.profile != null}",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
    ) {
        AppBackHeader(title = "作者主页", onBack = onBack)
        when {
            state.profile == null && state.videos.isEmpty() && state.isLoadingInitial -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    AppLoadingScreen("正在加载作者资料")
                }
            }

            state.profile == null && state.videos.isEmpty() && state.errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    AuthorErrorState(
                        message = state.errorMessage.orEmpty(),
                        onRetry = state::retry,
                    )
                }
            }

            else -> {
                val gridState = rememberLazyGridState()
                val shouldLoadMore by remember {
                    derivedStateOf {
                        val info = gridState.layoutInfo
                        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                        info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 4
                    }
                }
                LaunchedEffect(
                    shouldLoadMore,
                    state.videos.size,
                    state.hasMore,
                    state.isLoadingMore,
                    state.errorMessage,
                ) {
                    if (shouldLoadMore && state.hasMore &&
                        !state.isLoadingMore && state.errorMessage == null
                    ) {
                        state.loadMore()
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = 2.dp,
                        end = 2.dp,
                        bottom = 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        AuthorHeader(
                            profile = state.profile,
                            fallbackNickname = state.initialNickname,
                            fallbackAvatarUrl = state.initialAvatarUrl,
                            loadedCount = state.videos.size,
                        )
                    }

                    itemsIndexed(
                        items = state.videos,
                        key = { _, video -> video.id },
                    ) { index, video ->
                        AuthorVideoCard(
                            video = video,
                            onClick = { onOpenVideo(index) },
                        )
                    }

                    if (state.videos.isEmpty() && state.errorMessage == null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            AuthorEmptyVideos()
                        }
                    }

                    if (state.isLoadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            AuthorLoadingFooter()
                        }
                    }

                    state.errorMessage?.let { message ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            AuthorErrorFooter(
                                message = message,
                                onRetry = state::retry,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorHeader(
    profile: AuthorProfile?,
    fallbackNickname: String,
    fallbackAvatarUrl: String,
    loadedCount: Int,
) {
    val nickname = profile?.nickname?.takeIf { it.isNotBlank() }
        ?: fallbackNickname.ifBlank { "抖音作者" }
    val avatarUrl = profile?.avatarUrl?.takeIf { it.isNotBlank() } ?: fallbackAvatarUrl

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            UserAvatar(url = avatarUrl, name = nickname, size = 84.dp)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = nickname,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (profile != null) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "抖音号 ${profile.uid.ifBlank { "未获取" }}",
                        color = AppMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (profile.signature.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = profile.signature,
                            color = AppMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        if (profile != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AuthorStat(label = "关注", value = profile.followingCount)
                AuthorStat(label = "粉丝", value = profile.followerCount)
                AuthorStat(label = "获赞", value = profile.totalFavorited)
                AuthorStat(label = "作品", value = profile.awemeCount)
            }
        } else {
            Text(
                text = "作者资料暂时无法加载，仍可浏览已获取的投稿视频。",
                color = AppMuted,
                fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionDivider()
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "投稿视频",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "已加载 $loadedCount 个",
                color = AppMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun AuthorStat(label: String, value: Long) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formatCount(value),
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = AppMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun AuthorVideoCard(
    video: FeedVideo,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(8.dp))
            .background(AppSurface)
            .clickable(onClick = onClick),
    ) {
        if (video.coverUrl.isNotBlank()) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(48.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.Favorites.toImageVector(),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = formatCount(video.diggCount),
                color = Color.White,
                fontSize = 11.sp,
            )
        }
        Text(
            text = formatVideoDuration(video.durationMs),
            color = Color.White,
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp),
        )
    }
}

@Composable
private fun AuthorLoadingFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = null,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                foregroundColor = Color.White,
                backgroundColor = Color.White.copy(alpha = 0.16f),
            ),
            strokeWidth = 2.dp,
            size = 24.dp,
        )
    }
}

@Composable
private fun AuthorErrorFooter(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            color = AppMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("重试", color = Color.White, fontSize = 14.sp)
        }
    }
}

@Composable
private fun AuthorEmptyVideos() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "还没有投稿视频",
            color = AppMuted,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun AuthorErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = MiuixIcons.Symbol.MoreCircle.toImageVector(),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(46.dp),
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = "作者主页加载失败",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = message.ifBlank { "请稍后再试" },
            color = AppMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("再试一次", color = Color.White, fontSize = 15.sp)
        }
    }
}
