package com.tedangi.douyinmiuix.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tedangi.douyinmiuix.data.DouyinWebSigner
import com.tedangi.douyinmiuix.data.FeedVideo
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppSettings
import top.yukonga.miuix.kmp.icon.symbol.MoreCircle
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.toImageVector
import kotlinx.coroutines.CoroutineScope

@Composable
internal fun HomeScreen(
    signer: DouyinWebSigner,
    sessionVersion: Int,
    isLoggedIn: Boolean,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAuthor: (FeedVideo) -> Unit,
    onLoginRequired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = remember(signer, sessionVersion) { FeedUiState(signer, scope) }

    LaunchedEffect(state) {
        state.loadInitial()
    }
    DisposableEffect(state) {
        onDispose { state.dispose() }
    }

    if (state.videos.isEmpty()) {
        HomeEmptyState(
            state = state,
            isLoading = state.isInitialLoading,
            errorMessage = state.errorMessage,
            onRefresh = state::refresh,
            onRetry = state::retry,
            onOpenSettings = onOpenSettings,
            onOpenSearch = onOpenSearch,
        )
    } else {
        VideoPager(
            signer = signer,
            videos = state.videos,
            resetKey = state.generation,
            hasMore = state.hasMore,
            isLoadingMore = state.isLoadingMore,
            errorMessage = state.errorMessage,
            onLoadMore = state::loadMore,
            onRetry = state::retry,
            isAuthorMode = false,
            isLoggedIn = isLoggedIn,
            onLoginRequired = onLoginRequired,
            onOpenAuthor = onOpenAuthor,
            onLikeChange = state::applyLike,
            onCommentAdded = state::incrementCommentCount,
            topBar = {
                HomeTopBar(
                    busy = state.isRefreshing,
                    onRefresh = state::refresh,
                    onOpenSettings = onOpenSettings,
                    onOpenSearch = onOpenSearch,
                )
            },
        )
    }
}

@Composable
private fun HomeEmptyState(
    state: FeedUiState,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
    ) {
        if (isLoading) {
            AppLoadingScreen("正在加载推荐")
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.MoreCircle.toImageVector(),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(46.dp),
                )
                Spacer(Modifier.size(18.dp))
                Text(
                    text = "暂时没法刷视频",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    text = errorMessage?.takeIf { it.isNotBlank() } ?: "没有获取到视频，请稍后再试",
                    color = AppMuted,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.size(22.dp))
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("再试一次", color = Color.White, fontSize = 15.sp)
                }
            }
        }
        HomeTopBar(
            modifier = Modifier.align(Alignment.TopCenter),
            busy = isLoading || state.isRefreshing,
            onRefresh = onRefresh,
            onOpenSettings = onOpenSettings,
            onOpenSearch = onOpenSearch,
        )
    }
}

@Composable
private fun HomeTopBar(
    modifier: Modifier = Modifier,
    busy: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val context = LocalContext.current
    val tabs = listOf("推荐", "关注", "朋友")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "咪刷",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.width(6.dp))
        Box(modifier = Modifier.width(198.dp)) {
            TabRow(
                tabs = tabs,
                selectedTabIndex = 0,
                onTabSelected = { index ->
                    if (index != 0) {
                        Toast.makeText(
                            context,
                            "当前版本先做推荐流，${tabs[index]} 稍后支持",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                colors = TabRowDefaults.tabRowColors(
                    backgroundColor = Color.Transparent,
                    contentColor = Color.White.copy(alpha = 0.65f),
                    selectedBackgroundColor = Color.White.copy(alpha = 0.18f),
                    selectedContentColor = Color.White,
                ),
                minWidth = 64.dp,
                maxWidth = 64.dp,
                height = 32.dp,
                cornerRadius = 10.dp,
                itemSpacing = 3.dp,
            )
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onOpenSearch) {
            Icon(
                imageVector = MiuixIcons.Symbol.Search.toImageVector(),
                contentDescription = "搜索",
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = MiuixIcons.Symbol.AppSettings.toImageVector(),
                contentDescription = "设置",
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
        if (busy) {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    progress = null,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = Color.White,
                        backgroundColor = Color.White.copy(alpha = 0.16f),
                    ),
                    size = 22.dp,
                    strokeWidth = 2.dp,
                )
            }
        } else {
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                    contentDescription = "刷新",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
