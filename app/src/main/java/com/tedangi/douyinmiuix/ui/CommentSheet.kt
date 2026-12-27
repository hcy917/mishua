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
import androidx.compose.runtime.mutableStateMapOf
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
    val replyStates = remember(video.id) { mutableStateMapOf<String, ReplyThreadState>() }

    fun replyStateOf(commentId: String): ReplyThreadState =
        replyStates[commentId] ?: ReplyThreadState()

    suspend fun loadReplies(comment: FeedComment, loadMore: Boolean) {
        val current = replyStateOf(comment.cid)
        if (loadMore) {
            if (!current.hasMore || current.isLoadingMore || current.isLoading) return
        } else if (current.isLoading || current.isLoadingMore) {
            return
        }
        replyStates[comment.cid] = if (loadMore) {
            current.copy(isLoadingMore = true, errorMessage = null)
        } else {
            current.copy(expanded = true, isLoading = true, errorMessage = null)
        }
        try {
            val page = signer.fetchCommentReplies(
                awemeId = video.id,
                commentId = comment.cid,
                cursor = if (loadMore) current.cursor else 0L,
                count = 20,
            )
            val latest = replyStateOf(comment.cid)
            val merged = ArrayList<FeedComment>()
            val seen = HashSet<String>()
            if (loadMore) {
                latest.replies.forEach { if (seen.add(it.cid)) merged += it }
            } else {
                comment.replyPreview?.let { if (seen.add(it.cid)) merged += it }
                current.replies.forEach { if (seen.add(it.cid)) merged += it }
            }
            page.comments.forEach { if (seen.add(it.cid)) merged += it }
            replyStates[comment.cid] = latest.copy(
                replies = merged,
                cursor = page.cursor,
                hasMore = page.hasMore,
                loaded = true,
                isLoading = false,
                isLoadingMore = false,
                errorMessage = null,
            )
        } catch (e: CancellationException) {
            replyStates[comment.cid] = replyStateOf(comment.cid).copy(
                isLoading = false,
                isLoadingMore = false,
            )
            throw e
        } catch (e: Exception) {
            replyStates[comment.cid] = replyStateOf(comment.cid).copy(
                isLoading = false,
                isLoadingMore = false,
                errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "回复加载失败，请稍后重试",
            )
        }
    }

    fun toggleReplies(comment: FeedComment) {
        if (!isLoggedIn) {
            onLoginRequired()
            return
        }
        val current = replyStateOf(comment.cid)
        if (current.expanded) {
            replyStates[comment.cid] = current.copy(expanded = false)
            return
        }
        val preview = comment.replyPreview
        val repliesWithPreview = if (preview != null && current.replies.isEmpty()) {
            listOf(preview)
        } else {
            current.replies
        }
        val canUsePreviewOnly = preview != null &&
            comment.replyCount <= 1 &&
            !current.loaded &&
            !current.isLoading &&
            !current.isLoadingMore
        if (canUsePreviewOnly) {
            replyStates[comment.cid] = current.copy(
                expanded = true,
                replies = repliesWithPreview,
                loaded = true,
                hasMore = false,
                isLoading = false,
                isLoadingMore = false,
                errorMessage = null,
            )
            return
        }
        replyStates[comment.cid] = current.copy(
            expanded = true,
            replies = repliesWithPreview,
        )
        if (!current.loaded && !current.isLoading && !current.isLoadingMore) {
            scope.launch { loadReplies(comment, loadMore = false) }
        }
    }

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
                                val replyState = replyStates[comment.cid] ?: ReplyThreadState()
                                CommentThread(
                                    comment = comment,
                                    replyState = replyState,
                                    isLoggedIn = isLoggedIn,
                                    onLoginRequired = onLoginRequired,
                                    onToggleReplies = { toggleReplies(comment) },
                                    onLoadMoreReplies = {
                                        scope.launch { loadReplies(comment, loadMore = true) }
                                    },
                                    onRetryReplies = {
                                        scope.launch {
                                            loadReplies(
                                                comment = comment,
                                                loadMore = replyState.loaded,
                                            )
                                        }
                                    },
                                )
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

private data class ReplyThreadState(
    val expanded: Boolean = false,
    val replies: List<FeedComment> = emptyList(),
    val cursor: Long = 0L,
    val hasMore: Boolean = false,
    val loaded: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
)

@Composable
private fun CommentThread(
    comment: FeedComment,
    replyState: ReplyThreadState,
    isLoggedIn: Boolean,
    onLoginRequired: () -> Unit,
    onToggleReplies: () -> Unit,
    onLoadMoreReplies: () -> Unit,
    onRetryReplies: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        CommentRow(comment = comment)
        if (comment.replyCount > 0) {
            Text(
                text = when {
                    !isLoggedIn -> "登录后查看 ${formatCount(comment.replyCount)} 条回复"
                    replyState.expanded -> "收起回复"
                    else -> "展开 ${formatCount(comment.replyCount)} 条回复"
                },
                color = Color(0xFF9EC5FF),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (isLoggedIn) onToggleReplies() else onLoginRequired()
                    }
                    .padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            )
        }
        if (isLoggedIn && replyState.expanded) {
            when {
                replyState.isLoading && replyState.replies.isEmpty() -> {
                    Row(
                        modifier = Modifier.padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            progress = null,
                            size = 16.dp,
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = Color.White,
                                backgroundColor = Color.White.copy(alpha = 0.16f),
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在加载回复…", color = AppMuted, fontSize = 12.sp)
                    }
                }

                replyState.errorMessage != null && replyState.replies.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = replyState.errorMessage,
                            color = Color(0xFFFF9B9B),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "重试",
                            color = Color(0xFF9EC5FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable(onClick = onRetryReplies)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                else -> {
                    replyState.replies.forEach { reply ->
                        CommentRow(comment = reply, isReply = true)
                    }
                    if (replyState.errorMessage != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = replyState.errorMessage,
                                color = Color(0xFFFF9B9B),
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "重试",
                                color = Color(0xFF9EC5FF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clickable(onClick = onRetryReplies)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    } else if (replyState.isLoading || replyState.isLoadingMore) {
                        Row(
                            modifier = Modifier.padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                progress = null,
                                size = 16.dp,
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                    foregroundColor = Color.White,
                                    backgroundColor = Color.White.copy(alpha = 0.16f),
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (replyState.isLoading) "正在加载回复…" else "加载更多回复中…",
                                color = AppMuted,
                                fontSize = 12.sp,
                            )
                        }
                    } else if (replyState.hasMore) {
                        Text(
                            text = if (replyState.replies.isEmpty()) "加载回复" else "加载更多回复",
                            color = Color(0xFF9EC5FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onLoadMoreReplies)
                                .padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                        )
                    } else if (replyState.replies.isEmpty()) {
                        Text(
                            text = "暂无回复",
                            color = AppMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                        )
                    } else {
                        Text(
                            text = "已显示全部回复",
                            color = AppMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 62.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(comment: FeedComment, isReply: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isReply) 62.dp else 16.dp,
                end = 16.dp,
                top = if (isReply) 6.dp else 9.dp,
                bottom = if (isReply) 3.dp else 9.dp,
            ),
        verticalAlignment = Alignment.Top,
    ) {
        UserAvatar(
            url = comment.authorAvatarUrl,
            name = comment.authorNickname,
            size = if (isReply) 28.dp else 36.dp,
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
