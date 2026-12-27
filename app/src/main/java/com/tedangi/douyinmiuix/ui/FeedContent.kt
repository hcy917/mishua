package com.tedangi.douyinmiuix.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.tedangi.douyinmiuix.data.DOUYIN_DESKTOP_USER_AGENT
import com.tedangi.douyinmiuix.data.DouyinWebSigner
import com.tedangi.douyinmiuix.data.FeedVideo
import com.tedangi.douyinmiuix.data.formatCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.SoundWave
import top.yukonga.miuix.kmp.icon.symbol.VolumeOff
import top.yukonga.miuix.kmp.icon.symbol.VolumeUp
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
internal fun VideoPager(
    signer: DouyinWebSigner,
    videos: List<FeedVideo>,
    initialPage: Int = 0,
    resetKey: Int = 0,
    hasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    errorMessage: String? = null,
    onLoadMore: () -> Unit = {},
    onRetry: () -> Unit = {},
    isAuthorMode: Boolean = false,
    isLoggedIn: Boolean,
    onLoginRequired: () -> Unit,
    onOpenAuthor: (FeedVideo) -> Unit,
    onLikeChange: (String, Boolean) -> Unit,
    onCommentAdded: (String) -> Unit,
    topBar: @Composable () -> Unit,
    authorTotal: Int = 0,
    onPageChanged: (Int) -> Unit = {},
) {
    if (videos.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val safeInitialPage = initialPage.coerceIn(0, videos.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitialPage,
        pageCount = { videos.size },
    )
    val snackbarHostState = remember { SnackbarHostState() }
    var isInForeground by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var canLoadMore by remember { mutableStateOf(false) }
    var commentsForVideo by remember { mutableStateOf<FeedVideo?>(null) }
    var likingVideoIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isInForeground = true
                Lifecycle.Event.ON_PAUSE -> isInForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val currentOnPageChanged by rememberUpdatedState(onPageChanged)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { currentOnPageChanged(it) }
    }

    LaunchedEffect(pagerState, resetKey) {
        if (resetKey != 0) {
            pagerState.scrollToPage(0)
        }
        canLoadMore = true
    }

    LaunchedEffect(pagerState, resetKey, videos.size, hasMore, isLoadingMore, errorMessage) {
        snapshotFlow { Triple(canLoadMore, pagerState.settledPage, videos.size) }
            .distinctUntilChanged()
            .collect { (ready, page, size) ->
                if (ready && hasMore && !isLoadingMore && errorMessage == null &&
                    size > 0 && page >= size - 3
                ) {
                    onLoadMore()
                }
            }
    }

    LaunchedEffect(errorMessage) {
        val message = errorMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = "重试",
            withDismissAction = true,
        )
        if (result == SnackbarResult.ActionPerformed) {
            onRetry()
        }
    }

    fun toggleLike(video: FeedVideo) {
        if (!isLoggedIn) {
            onLoginRequired()
            return
        }
        if (video.id in likingVideoIds) return
        likingVideoIds = likingVideoIds + video.id
        scope.launch {
            try {
                val result = signer.likeAweme(
                    awemeId = video.id,
                    type = if (video.isLiked) 0 else 1,
                    itemType = if (video.awemeType == 107) 1 else 0,
                )
                onLikeChange(video.id, result.isLiked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(e.message ?: "点赞失败，请稍后重试")
            } finally {
                likingVideoIds = likingVideoIds - video.id
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
        ) { page ->
            val video = videos.getOrNull(page) ?: return@VerticalPager
            VideoPage(
                video = video,
                page = page,
                total = if (isAuthorMode && authorTotal > 0) authorTotal else videos.size,
                isActive = pagerState.settledPage == page,
                isInForeground = isInForeground,
                isMuted = isMuted,
                isAuthorMode = isAuthorMode,
                isLikeBusy = video.id in likingVideoIds,
                onLikeClick = { toggleLike(video) },
                onCommentsClick = { commentsForVideo = video },
                onShareClick = { shareVideo(context, video) },
                onMuteClick = { isMuted = !isMuted },
                onAvatarClick = { onOpenAuthor(video) },
            )
        }

        topBar()

        SnackbarHost(
            state = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 18.dp),
        )

        commentsForVideo?.let { video ->
            CommentSheet(
                signer = signer,
                video = video,
                isLoggedIn = isLoggedIn,
                onDismiss = { commentsForVideo = null },
                onLoginRequired = {
                    commentsForVideo = null
                    onLoginRequired()
                },
                onCommentAdded = onCommentAdded,
            )
        }
    }
}

@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun VideoPage(
    video: FeedVideo,
    page: Int,
    total: Int,
    isActive: Boolean,
    isInForeground: Boolean,
    isMuted: Boolean,
    isAuthorMode: Boolean,
    isLikeBusy: Boolean,
    onLikeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onShareClick: () -> Unit,
    onMuteClick: () -> Unit,
    onAvatarClick: () -> Unit,
) {
    val context = LocalContext.current
    var playbackState by remember(video.id) { mutableStateOf(Player.STATE_BUFFERING) }
    var playerError by remember(video.id) { mutableStateOf<String?>(null) }
    var isPaused by remember(video.id) { mutableStateOf(false) }

    val player = remember(context, video.id) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(DOUYIN_DESKTOP_USER_AGENT)
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.douyin.com/"))
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply { repeatMode = Player.REPEAT_MODE_ONE }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(newState: Int) {
                playbackState = newState
                if (newState == Player.STATE_READY) {
                    playerError = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = "播放失败（${error.errorCodeName}）"
                playbackState = Player.STATE_IDLE
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(video.id) {
        playbackState = Player.STATE_BUFFERING
        playerError = null
        isPaused = false
        onDispose { }
    }

    LaunchedEffect(player, video.id, isActive) {
        if (isActive) {
            if (player.currentMediaItem?.mediaId != video.id) {
                playerError = null
                playbackState = Player.STATE_BUFFERING
                player.setMediaItem(
                    MediaItem.Builder()
                        .setUri(video.videoUrl)
                        .setMediaId(video.id)
                        .setMimeType(MimeTypes.VIDEO_MP4)
                        .build(),
                )
                player.prepare()
            } else if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
        }
    }

    LaunchedEffect(player, isActive, isInForeground, isPaused) {
        player.playWhenReady = isActive && isInForeground && !isPaused
    }

    LaunchedEffect(player, isMuted) {
        player.volume = if (isMuted) 0f else 1f
    }

    val showCover = !isActive ||
        player.currentMediaItem?.mediaId != video.id ||
        playbackState != Player.STATE_READY ||
        playerError != null
    val hasPrepared = player.currentMediaItem?.mediaId == video.id

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(video.id, isActive, playerError, playbackState) {
                detectTapGestures {
                    if (isActive && playerError == null &&
                        playbackState != Player.STATE_BUFFERING &&
                        playbackState != Player.STATE_IDLE
                    ) {
                        isPaused = !isPaused
                    }
                }
            },
    ) {
        VideoSurface(
            player = player,
            video = video,
            modifier = Modifier.fillMaxSize(),
        )

        if (showCover) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = video.description,
                contentScale = if (video.isPortrait) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.08f)),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(360.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.86f),
                        ),
                    ),
                ),
        )

        BottomInfo(
            video = video,
            page = page,
            total = total,
            isAuthorMode = isAuthorMode,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 18.dp)
                .padding(end = 78.dp),
        )

        RightRail(
            video = video,
            isMuted = isMuted,
            isLikeBusy = isLikeBusy,
            onLikeClick = onLikeClick,
            onCommentsClick = onCommentsClick,
            onShareClick = onShareClick,
            onMuteClick = onMuteClick,
            onAvatarClick = onAvatarClick,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 8.dp)
                .padding(bottom = 64.dp)
                .navigationBarsPadding(),
        )

        if (isActive && isPaused && playerError == null &&
            playbackState != Player.STATE_BUFFERING &&
            playbackState != Player.STATE_IDLE
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.32f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Play.toImageVector(),
                    contentDescription = "继续播放",
                    modifier = Modifier.size(34.dp),
                    tint = Color.White,
                )
            }
        }

        if (isActive && playerError == null && hasPrepared &&
            playbackState == Player.STATE_BUFFERING
        ) {
            CircularProgressIndicator(
                progress = null,
                modifier = Modifier.align(Alignment.Center),
                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                    foregroundColor = Color.White,
                    backgroundColor = Color.White.copy(alpha = 0.18f),
                ),
                strokeWidth = 3.dp,
                size = 36.dp,
            )
        }

        if (isActive && playerError != null) {
            PlaybackErrorCard(
                message = playerError ?: "播放失败",
                onRetry = {
                    playerError = null
                    playbackState = Player.STATE_BUFFERING
                    isPaused = false
                    player.setMediaItem(
                        MediaItem.Builder()
                            .setUri(video.videoUrl)
                            .setMediaId(video.id)
                            .setMimeType(MimeTypes.VIDEO_MP4)
                            .build(),
                    )
                    player.prepare()
                    player.playWhenReady = true
                },
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun VideoSurface(
    player: ExoPlayer,
    video: FeedVideo,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setKeepContentOnPlayerReset(true)
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = if (video.isPortrait) {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            } else {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun RightRail(
    video: FeedVideo,
    isMuted: Boolean,
    isLikeBusy: Boolean,
    onLikeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onShareClick: () -> Unit,
    onMuteClick: () -> Unit,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UserAvatar(
            url = video.avatarUrl,
            name = video.author,
            size = 46.dp,
            modifier = Modifier.clickable(onClick = onAvatarClick),
        )

        RailAction(
            icon = MiuixIcons.Symbol.FavoritesFill.toImageVector(),
            contentDescription = "取消点赞",
            count = formatCount(video.diggCount),
            tint = if (video.isLiked) AppLikeColor else Color.White,
            iconBackground = Color.Black.copy(alpha = 0.22f),
            enabled = !isLikeBusy,
            onClick = onLikeClick,
        )

        RailAction(
            icon = MiuixIcons.Symbol.Messages.toImageVector(),
            contentDescription = "评论",
            count = formatCount(video.commentCount),
            onClick = onCommentsClick,
        )

        RailAction(
            icon = MiuixIcons.Symbol.Share.toImageVector(),
            contentDescription = "分享",
            count = formatCount(video.shareCount),
            onClick = onShareClick,
        )

        RailAction(
            icon = if (isMuted) {
                MiuixIcons.Symbol.VolumeOff.toImageVector()
            } else {
                MiuixIcons.Symbol.VolumeUp.toImageVector()
            },
            contentDescription = if (isMuted) "取消静音" else "静音",
            count = null,
            onClick = onMuteClick,
        )
    }
}

@Composable
private fun RailAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    count: String?,
    onClick: () -> Unit,
    tint: Color = Color.White,
    iconBackground: Color = Color.Black.copy(alpha = 0.22f),
    enabled: Boolean = true,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            backgroundColor = iconBackground,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(26.dp),
                tint = tint,
            )
        }
        if (count != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = count,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                style = AppOverlayTextStyle,
            )
        }
    }
}

@Composable
private fun BottomInfo(
    video: FeedVideo,
    page: Int,
    total: Int,
    isAuthorMode: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = "@${video.author.ifBlank { "抖音用户" }} · ${formatVideoDuration(video.durationMs)}",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = AppOverlayTextStyle,
        )
        if (video.description.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            Text(
                text = video.description,
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                style = AppOverlayTextStyle,
            )
        }
        Spacer(Modifier.height(9.dp))
        if (isAuthorMode) {
            Text(
                text = "${page + 1}/$total",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                style = AppOverlayTextStyle,
            )
        } else if (video.musicTitle.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = MiuixIcons.Symbol.SoundWave.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = Color.White.copy(alpha = 0.92f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = video.musicTitle,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppOverlayTextStyle,
                )
            }
        }
    }
}

@Composable
private fun PlaybackErrorCard(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 28.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AppSurface.copy(alpha = 0.94f))
            .padding(horizontal = 22.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "视频暂时无法播放",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("重试播放")
        }
    }
}

private fun shareVideo(context: Context, video: FeedVideo) {
    val text = buildString {
        append("@")
        append(video.author.ifBlank { "抖音用户" })
        if (video.description.isNotBlank()) {
            append("\n")
            append(video.description)
        }
        append("\nhttps://www.douyin.com/video/")
        append(video.id)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "分享视频"))
    }
}
