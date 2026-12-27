package com.tedangi.douyinmiuix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tedangi.douyinmiuix.data.DouyinWebSigner
import com.tedangi.douyinmiuix.data.FeedComment
import com.tedangi.douyinmiuix.data.FeedVideo
import com.tedangi.douyinmiuix.data.formatCount
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
internal fun CommentSheet(
    signer: DouyinWebSigner,
    video: FeedVideo,
    isLoggedIn: Boolean,
    onDismiss: () -> Unit,
    onLoginRequired: () -> Unit,
    onCommentAdded: (String) -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    var comments by remember(video.id) { mutableStateOf<List<FeedComment>>(emptyList()) }
    var cursor by remember(video.id) { mutableStateOf(0L) }
    var hasMore by remember(video.id) { mutableStateOf(false) }
    var total by remember(video.id) { mutableStateOf(video.commentCount) }
    var isInitialLoading by remember(video.id) { mutableStateOf(true) }
    var isLoadingMore by remember(video.id) { mutableStateOf(false) }
    var errorMessage by remember(video.id) { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var isSending by remember { mutableStateOf(false) }

    suspend fun loadInitial() {
        errorMessage = null
        isInitialLoading = true
        try {
            val page = signer.fetchComments(video.id, 0L, 20)
            comments = page.comments
            cursor = page.cursor
            hasMore = page.hasMore
            total = page.total
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "评论加载失败，请稍后重试"
        } finally {
            isInitialLoading = false
        }
    }

    suspend fun loadMore() {
        if (isLoadingMore || isInitialLoading || !hasMore) return
        isLoadingMore = true
        errorMessage = null
        try {
            val page = signer.fetchComments(video.id, cursor, 20)
            val existing = comments.mapTo(HashSet()) { it.cid }
            comments = comments + page.comments.filter { existing.add(it.cid) }
            cursor = page.cursor
            hasMore = page.hasMore
            total = page.total
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "加载更多评论失败"
        } finally {
            isLoadingMore = false
        }
    }

    LaunchedEffect(video.id) {
        loadInitial()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.80f)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(AppSurface)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(44.dp))
                Text(
                    text = if (total > 0) "评论 ${formatCount(total)}" else "评论",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = "关闭评论",
                        modifier = Modifier.size(24.dp),
                        tint = Color.White,
                    )
                }
            }
            SectionDivider()

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    isInitialLoading && comments.isEmpty() -> {
                        CircularProgressIndicator(
                            progress = null,
                            modifier = Modifier.align(Alignment.Center),
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = Color.White,
                                backgroundColor = Color.White.copy(alpha = 0.16f),
                            ),
                            size = 36.dp,
                            strokeWidth = 3.dp,
                        )
                    }

                    errorMessage != null && comments.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                color = Color(0xFFFF9B9B),
                                fontSize = 14.sp,
                            )
                            Spacer(Modifier.size(14.dp))
                            Button(
                                onClick = { scope.launch { loadInitial() } },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) {
                                Text("重新加载", color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }

                    comments.isEmpty() -> {
                        Text(
                            text = "还没有评论，来抢沙发",
                            color = AppMuted,
                            fontSize = 14.sp,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
                        ) {
                            items(comments) { comment ->
                                CommentRow(comment)
                            }
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        isLoadingMore -> {
                                            CircularProgressIndicator(
                                                progress = null,
                                                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                                    foregroundColor = Color.White,
                                                    backgroundColor = Color.White.copy(alpha = 0.16f),
                                                ),
                                                size = 24.dp,
                                                strokeWidth = 2.dp,
                                            )
                                        }

                                        hasMore -> {
                                            Button(
                                                onClick = { scope.launch { loadMore() } },
                                                colors = ButtonDefaults.buttonColors(),
                                            ) {
                                                Text("加载更多评论", color = Color.White, fontSize = 13.sp)
                                            }
                                        }

                                        else -> {
                                            Text("没有更多评论了", color = AppMuted, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            errorMessage?.takeIf { comments.isNotEmpty() }?.let { message ->
                Text(
                    text = message,
                    color = Color(0xFFFF9B9B),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            SectionDivider()
            if (isLoggedIn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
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
                        label = "说点什么…",
                        useLabelAsPlaceholder = true,
                        enabled = !isSending,
                        singleLine = true,
                    )
                    Button(
                        onClick = {
                            val content = text.text.trim()
                            if (content.isEmpty() || isSending) return@Button
                            isSending = true
                            errorMessage = null
                            scope.launch {
                                try {
                                    signer.publishComment(video.id, content)
                                    text = TextFieldValue("")
                                    onCommentAdded(video.id)
                                    loadInitial()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "发表评论失败"
                                } finally {
                                    isSending = false
                                }
                            }
                        },
                        enabled = text.text.isNotBlank() && !isSending,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text("发送", color = Color.White, fontSize = 14.sp)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "登录后参与评论",
                        color = AppMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onLoginRequired,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text("去登录", color = Color.White, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(comment: FeedComment) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        UserAvatar(
            url = comment.authorAvatarUrl,
            name = comment.authorNickname,
            size = 36.dp,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.authorNickname.ifBlank { "抖音用户" },
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatCommentTime(comment.createTimeSeconds),
                    color = AppMuted,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.size(4.dp))
            Text(
                text = comment.text,
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.size(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "赞 ${formatCount(comment.diggCount)}",
                    color = AppMuted,
                    fontSize = 11.sp,
                )
                if (comment.replyCount > 0) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "回复 ${formatCount(comment.replyCount)}",
                        color = AppMuted,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

private fun formatCommentTime(seconds: Long): String {
    if (seconds <= 0L) return ""
    val nowSeconds = System.currentTimeMillis() / 1000L
    val delta = (nowSeconds - seconds).coerceAtLeast(0L)
    return when {
        delta < 60L -> "刚刚"
        delta < 3600L -> "${delta / 60L} 分钟前"
        delta < 86400L -> "${delta / 3600L} 小时前"
        delta < 7L * 86400L -> "${delta / 86400L} 天前"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(seconds * 1000L))
    }
}
