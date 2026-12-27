package com.tedangi.douyinmiuix.ui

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.tedangi.douyinmiuix.data.FeedVideo
import com.tedangi.douyinmiuix.data.formatCount
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
internal fun SearchScreen(
    state: SearchState,
    isLoggedIn: Boolean,
    onBack: () -> Unit,
    onOpenVideo: (Int) -> Unit,
    onLoginRequired: () -> Unit,
) {
    BackHandler {
        onBack()
    }

    var text by remember(state) { mutableStateOf(TextFieldValue(state.query)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
    ) {
        AppBackHeader(title = "搜索", onBack = onBack)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                insideMargin = DpSize(12.dp, 10.dp),
                cornerRadius = 22.dp,
                label = "搜索视频",
                useLabelAsPlaceholder = true,
                enabled = isLoggedIn,
                singleLine = true,
            )
            Button(
                onClick = { state.search(text.text) },
                enabled = isLoggedIn && text.text.isNotBlank() && !state.isLoadingInitial,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("搜索", color = Color.White, fontSize = 14.sp)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                !isLoggedIn -> SearchMessage(
                    title = "登录后才能搜索视频",
                    message = "使用已登录的抖音账号搜索感兴趣的视频",
                    actionLabel = "去登录",
                    onAction = onLoginRequired,
                )

                state.isLoadingInitial -> AppLoadingScreen("正在搜索视频")

                state.hasSearched && state.videos.isEmpty() && state.errorMessage != null -> {
                    val message = state.errorMessage.orEmpty().ifBlank { "请稍后再试" }
                    val requiresLogin = message.contains("登录")
                    SearchMessage(
                        title = "搜索失败",
                        message = message,
                        actionLabel = if (requiresLogin) "去登录" else "重试",
                        onAction = if (requiresLogin) onLoginRequired else state::retry,
                    )
                }

                state.hasSearched && state.videos.isEmpty() -> SearchMessage(
                    title = "没有找到相关视频",
                    message = "换个关键词再试试",
                )

                !state.hasSearched -> SearchMessage(
                    title = "搜索抖音视频",
                    message = "输入关键词，找到想看的视频",
                )

                else -> SearchResults(
                    state = state,
                    onOpenVideo = onOpenVideo,
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    state: SearchState,
    onOpenVideo: (Int) -> Unit,
) {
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
        columns = GridCells.Fixed(2),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 12.dp,
            end = 12.dp,
            top = 4.dp,
            bottom = 24.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(
            items = state.videos,
            key = { _, video -> video.id },
        ) { index, video ->
            SearchResultCard(
                video = video,
                onClick = { onOpenVideo(index) },
            )
        }

        if (state.isLoadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SearchLoadingFooter()
            }
        }

        state.errorMessage?.let { message ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                SearchErrorFooter(
                    message = message,
                    onRetry = state::retry,
                )
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    video: FeedVideo,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(10.dp))
                .background(AppSurface),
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
        Spacer(Modifier.height(6.dp))
        Text(
            text = video.description.ifBlank { "抖音视频" },
            color = Color.White,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "@" + video.author.ifBlank { "抖音作者" },
            color = AppMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchLoadingFooter() {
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
private fun SearchErrorFooter(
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
private fun SearchMessage(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = MiuixIcons.Symbol.Search.toImageVector(),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(46.dp),
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = message,
            color = AppMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(actionLabel, color = Color.White, fontSize = 15.sp)
            }
        }
    }
}
