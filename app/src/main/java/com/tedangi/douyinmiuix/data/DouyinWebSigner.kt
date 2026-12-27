package com.tedangi.douyinmiuix.data

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

const val DOUYIN_DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36"

const val DOUYIN_HOME_URL = "https://www.douyin.com/"

fun hasDouyinLoginCookie(cookieHeader: String?): Boolean {
    if (cookieHeader.isNullOrBlank()) return false
    return cookieHeader.split(';').any { part ->
        val name = part.substringBefore('=', "").trim()
        name == "sessionid" || name == "sessionid_ss" || name == "sid_tt"
    }
}

/**
 * Hidden, same-origin WebView used both as a cookie/session container and as the
 * runtime that signs Douyin web APIs.  The page's own JavaScript adds a_bogus /
 * msToken to fetch() requests; the app never attempts to calculate those itself.
 */
class DouyinWebSigner(private val activity: Activity) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val opsMutex = Mutex()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val requestCounter = AtomicInteger(0)
    private var webView: WebView? = null
    private var pageReady = false
    private var pageError: String? = null
    private var warmedUp = false
    private var destroyed = false
    private var reloadScheduled = false
    private var reloadRunnable: Runnable? = null

    init {
        createWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() {
        val container = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val view = WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = false
            settings.blockNetworkImage = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.setSupportZoom(false)
            settings.userAgentString = DOUYIN_DESKTOP_USER_AGENT
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            alpha = 0f
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setOnTouchListener { _, _ -> true }
            overScrollMode = View.OVER_SCROLL_NEVER
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    if (request == null || !request.isForMainFrame) return false
                    return !isDouyinUrl(request.url?.toString())
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (isDouyinUrl(url)) {
                        pageReady = false
                        pageError = null
                        warmedUp = false
                        cancelScheduledReload()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!isDouyinUrl(url)) return
                    // A failed main-frame load still reaches onPageFinished while the
                    // WebView sits on chrome-error://. It must not be treated as ready.
                    pageReady = pageError == null
                    if (pageReady) cancelScheduledReload()
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        pageReady = false
                        pageError = error?.description?.toString()?.takeIf { it.isNotBlank() }
                            ?: "页面加载失败"
                        scheduleReloadIfNeeded()
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?,
                ) {
                    if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                        pageReady = false
                        pageError = "页面加载失败（HTTP ${errorResponse?.statusCode}）"
                        scheduleReloadIfNeeded()
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?,
                ) {
                    val failing = error?.url
                    val current = view?.url
                    if (failing != null && current != null && sameUrl(failing, current)) {
                        pageReady = false
                        pageError = "HTTPS 页面加载失败"
                        scheduleReloadIfNeeded()
                    }
                    handler?.cancel()
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    val url = request?.url?.toString() ?: return null
                    return if (isVideoRequest(url)) blockedVideoResponse() else null
                }
            }
            addJavascriptInterface(Bridge(), BRIDGE_NAME)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        container.addView(
            view,
            0,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        webView = view
    }

    /**
     * Clears the current cookie/localStorage state, applies an optional cookie
     * header and reloads the Douyin homepage. The caller can use null for an
     * anonymous session.
     */
    suspend fun switchSession(cookieHeader: String?): Unit {
        opsMutex.withLock {
            withContext(Dispatchers.Main.immediate) {
                switchSessionOnMain(cookieHeader)
            }
        }
    }

    /**
     * Adopts the cookies already present in the shared WebView cookie jar, for example
     * immediately after a user has logged in from the visible login WebView. Clearing
     * or re-injecting cookies here would also affect that visible WebView and can
     * interrupt the tail end of Douyin's login flow, so this path only reloads the
     * hidden signing page.
     */
    suspend fun adoptCurrentSession(): Unit {
        opsMutex.withLock {
            withContext(Dispatchers.Main.immediate) {
                if (destroyed) throw FeedException("抖音会话已关闭")
                val view = webView ?: throw FeedException("抖音会话不可用")
                pageReady = false
                pageError = null
                warmedUp = false
                cancelScheduledReload()
                pending.values.forEach { it.completeExceptionally(FeedException("会话已刷新")) }
                pending.clear()
                view.loadUrl(DOUYIN_HOME_URL)
                awaitPageReadyOnMain()
            }
        }
    }

    private suspend fun switchSessionOnMain(cookieHeader: String?) {
        if (destroyed) throw FeedException("抖音会话已关闭")
        val view = webView ?: throw FeedException("抖音会话不可用")
        pageReady = false
        pageError = null
        warmedUp = false
        cancelScheduledReload()
        pending.values.forEach { it.completeExceptionally(FeedException("会话已切换")) }
        pending.clear()

        view.evaluateJavascript(
            "try { localStorage.clear(); sessionStorage.clear(); } catch (e) {}",
            null,
        )

        val cookieManager = CookieManager.getInstance()
        val cleared = withTimeoutOrNull(COOKIE_CLEAR_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { continuation ->
                cookieManager.removeAllCookies {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            }
        }
        if (cleared == null) {
            Log.w(TAG, "removeAllCookies callback timed out; continuing session switch")
        }
        if (!cookieHeader.isNullOrBlank()) {
            cookieHeader.split(';').forEach { part ->
                val cookie = part.trim()
                if (cookie.contains('=')) {
                    cookieManager.setCookie(COOKIE_URL, cookie)
                }
            }
        }
        cookieManager.flush()
        view.loadUrl(DOUYIN_HOME_URL)
        awaitPageReadyOnMain()
    }

    suspend fun fetchFeed(refreshIndex: Int): FeedPage {
        var last: Exception? = null
        repeat(MAX_FETCH_ATTEMPTS) { attempt ->
            try {
                val payload = execute { requestId ->
                    buildFeedScript(requestId, refreshIndex)
                }
                val page = FeedJsonParser.parse(payload)
                if (page.videos.isEmpty()) {
                    throw FeedException("没有获取到视频，请稍后重试")
                }
                return page
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt < MAX_FETCH_ATTEMPTS - 1) delay(RETRY_DELAY_MS)
            }
        }
        throw FeedException("获取推荐失败：${last?.message ?: "未知错误"}")
    }

    suspend fun fetchSelf(timeoutMs: Long = SELF_TIMEOUT_MS): AuthorProfile? {
        val payload = execute(timeoutMs = timeoutMs) { requestId ->
            buildRawGetScript(requestId, profileSelfPath())
        }
        val profile = FeedJsonParser.parseProfileResponse(payload)
        if (profile == null) {
            val root = runCatching { JSONObject(payload) }.getOrNull()
            Log.w(
                TAG,
                "fetchSelf returned no profile; status=${root?.optInt("status_code", -1)} " +
                    "msg=${root?.optString("status_msg").orEmpty()}",
            )
        }
        return profile
    }

    suspend fun fetchProfile(secUid: String): AuthorProfile {
        require(secUid.isNotBlank()) { "secUid 不能为空" }
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                val path = "/aweme/v1/web/user/profile/other/?sec_user_id=${encode(secUid)}"
                val payload = execute { requestId -> buildRawGetScript(requestId, path) }
                return FeedJsonParser.parseProfileResponse(payload)
                    ?: throw FeedException("作者不存在或资料不可用")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == 0) delay(RETRY_DELAY_MS)
            }
        }
        throw FeedException("获取作者资料失败：${last?.message ?: "未知错误"}")
    }

    suspend fun fetchAuthorPosts(secUid: String, cursor: Long): FeedPage {
        require(secUid.isNotBlank()) { "secUid 不能为空" }
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                val path = authorPostsPath(secUid, cursor)
                val payload = execute { requestId ->
                    buildVideoListScript(requestId, path)
                }
                return FeedJsonParser.parse(payload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == 0) delay(RETRY_DELAY_MS)
            }
        }
        throw FeedException("获取作者作品失败：${last?.message ?: "未知错误"}")
    }

    suspend fun fetchSearchVideos(
        keyword: String,
        offset: Int,
        count: Int = SEARCH_PAGE_SIZE,
        searchId: String = "",
    ): SearchPage {
        require(keyword.isNotBlank()) { "搜索关键词不能为空" }
        require(offset >= 0) { "搜索偏移量不能为负数" }
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                val path = searchPath(keyword, offset, count, searchId)
                val payload = execute { requestId ->
                    buildSearchScript(requestId, path, offset, searchReferrer(keyword))
                }
                return FeedJsonParser.parseSearch(payload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == 0) delay(RETRY_DELAY_MS)
            }
        }
        throw FeedException("搜索视频失败：${last?.message ?: "未知错误"}")
    }

    suspend fun fetchComments(awemeId: String, cursor: Long, count: Int = 20): CommentPage {
        require(awemeId.isNotBlank()) { "awemeId 不能为空" }
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                val encodedAweme = encode(awemeId)
                val path = "/aweme/v1/web/comment/list/" +
                    "?device_platform=webapp&aid=6383&channel=channel_pc_web" +
                    "&aweme_id=$encodedAweme&item_id=$encodedAweme" +
                    "&item_type=0&whale_cut_token=&cut_version=1&rcFT=" +
                    "&insert_ids=&pc_img_format=0" +
                    "&cursor=$cursor&count=$count"
                val payload = execute { requestId ->
                    buildCommentsScript(requestId, path)
                }
                return FeedJsonParser.parseComments(payload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == 0) delay(RETRY_DELAY_MS)
            }
        }
        throw FeedException("评论加载失败：${last?.message ?: "未知错误"}")
    }

    suspend fun fetchCommentReplies(
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int = 20,
    ): CommentPage {
        require(awemeId.isNotBlank()) { "awemeId 不能为空" }
        require(commentId.isNotBlank()) { "commentId 不能为空" }
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                val encodedAweme = encode(awemeId)
                val encodedComment = encode(commentId)
                val path = "/aweme/v1/web/comment/list/reply/" +
                    "?device_platform=webapp&aid=6383&channel=channel_pc_web" +
                    "&item_id=$encodedAweme&comment_id=$encodedComment" +
                    "&item_type=0&whale_cut_token=&cut_version=1" +
                    "&cursor=$cursor&count=$count"
                val payload = execute { requestId ->
                    buildCommentsScript(requestId, path, videoReferrer(awemeId))
                }
                return FeedJsonParser.parseComments(payload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == 0) delay(RETRY_DELAY_MS)
            }
        }
        throw FeedException("回复加载失败：${last?.message ?: "未知错误"}")
    }

    /** type: 1 like, 0 unlike. itemType: 1 for awemeType 107, otherwise 0. */
    suspend fun likeAweme(awemeId: String, type: Int, itemType: Int): LikeResult {
        val form = "aweme_id=${encode(awemeId)}&type=$type&item_type=$itemType"
        val path = "/aweme/v1/web/commit/item/digg/" +
            "?device_platform=webapp&aid=6383&channel=channel_pc_web"
        val payload = execute { requestId ->
            buildFormPostScript(requestId, path, form)
        }
        return FeedJsonParser.parseLike(payload)
    }

    suspend fun publishComment(awemeId: String, text: String): String {
        val form = buildString {
            append("reply_id=0")
            append("&reply_to_reply_id=0")
            append("&aweme_id=").append(encode(awemeId))
            append("&text=").append(encode(text))
            append("&text_extra=").append(encode("[]"))
            append("&comment_send_celltime=0")
            append("&comment_video_celltime=0")
        }
        val path = "/aweme/v1/web/comment/publish" +
            "?app_name=aweme&enter_from=video_detail&previous_page=video_detail" +
            "&device_platform=webapp&aid=6383&channel=channel_pc_web"
        val payload = execute { requestId ->
            buildFormPostScript(requestId, path, form)
        }
        return FeedJsonParser.parsePublish(payload)
    }

    fun destroy() {
        mainHandler.post {
            if (destroyed) return@post
            destroyed = true
            cancelScheduledReload()
            pending.values.forEach { it.completeExceptionally(FeedException("会话已关闭")) }
            pending.clear()
            val view = webView
            webView = null
            (view?.parent as? ViewGroup)?.removeView(view)
            view?.removeJavascriptInterface(BRIDGE_NAME)
            view?.stopLoading()
            view?.loadUrl("about:blank")
            view?.destroy()
        }
    }

    private suspend fun execute(timeoutMs: Long = REQUEST_TIMEOUT_MS, script: (String) -> String): String =
        opsMutex.withLock {
            withContext(Dispatchers.Main.immediate) {
                awaitPageReadyOnMain()
                val view = webView ?: throw FeedException("抖音会话不可用")
                val requestId = requestCounter.incrementAndGet().toString()
                val deferred = CompletableDeferred<String>()
                pending[requestId] = deferred
                Log.d(TAG, "request $requestId timeout=$timeoutMs")
                try {
                    view.evaluateJavascript(script(requestId), null)
                    withTimeout(timeoutMs) { deferred.await() }
                } catch (e: TimeoutCancellationException) {
                    throw FeedException("抖音接口请求超时，请稍后重试")
                } finally {
                    pending.remove(requestId)
                }
            }
        }

    private suspend fun awaitPageReadyOnMain() {
        val deadline = SystemClock.uptimeMillis() + PAGE_LOAD_TIMEOUT_MS
        while (true) {
            if (destroyed) throw FeedException("抖音会话已关闭")
            if (pageReady) {
                if (!warmedUp) {
                    delay(SIGNATURE_WARMUP_MS)
                    if (pageReady) warmedUp = true
                    continue
                }
                return
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw FeedException("抖音页面加载超时，请检查网络后重试")
            }
            delay(200)
        }
    }

    private fun scheduleReloadIfNeeded() {
        if (destroyed || reloadScheduled) return
        reloadScheduled = true
        val runnable = Runnable {
            reloadRunnable = null
            reloadScheduled = false
            if (destroyed) return@Runnable
            if (pageError != null) {
                pageReady = false
                webView?.loadUrl(DOUYIN_HOME_URL)
            }
        }
        reloadRunnable = runnable
        mainHandler.postDelayed(runnable, RELOAD_INTERVAL_MS)
    }

    private fun cancelScheduledReload() {
        reloadRunnable?.let { mainHandler.removeCallbacks(it) }
        reloadRunnable = null
        reloadScheduled = false
    }

    private fun blockedVideoResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    private fun isVideoRequest(url: String): Boolean {
        val lower = url.lowercase()
        if (lower.contains("douyinvod.com")) return true
        if (lower.contains("/aweme/v1/play/")) return true
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return path.endsWith(".mp4") ||
            path.endsWith(".m3u8") ||
            path.endsWith(".ts") ||
            path.endsWith(".flv") ||
            path.endsWith(".webm")
    }

    private fun isDouyinUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = Uri.parse(url).host ?: return false
        return host == "douyin.com" || host.endsWith(".douyin.com")
    }

    private fun sameUrl(first: String, second: String): Boolean {
        return Uri.parse(first).host == Uri.parse(second).host
    }

    private fun profileSelfPath(): String =
        "/aweme/v1/web/user/profile/self/?device_platform=webapp&aid=6383" +
            "&channel=channel_pc_web&publish_video_strategy_type=2" +
            "&source=channel_pc_web&personal_center_strategy=1"

    private fun authorPostsPath(secUid: String, cursor: Long): String {
        val encodedSec = encode(secUid)
        return if (cursor <= 0L) {
            "/aweme/v1/web/aweme/post/?device_platform=webapp&aid=6383&channel=channel_pc_web" +
                "&sec_user_id=$encodedSec&cursor=0&count=100"
        } else {
            "/aweme/v1/web/aweme/post/?device_platform=webapp&aid=6383&channel=channel_pc_web" +
                "&sec_user_id=$encodedSec&max_cursor=$cursor&locate_query=false" +
                "&show_live_replay_strategy=1&need_time_list=1&time_list_query=0" +
                "&whale_cut_token=&cut_version=1&count=100&publish_video_strategy_type=2" +
                "&from_user_page=1&update_version_code=170400&pc_client_type=1"
        }
    }

    private fun videoReferrer(awemeId: String): String =
        "https://www.douyin.com/video/${encode(awemeId)}"

    private fun searchReferrer(keyword: String): String =
        "https://www.douyin.com/search/${encode(keyword)}?type=video"

    private fun searchPath(
        keyword: String,
        offset: Int,
        count: Int,
        searchId: String,
    ): String = buildString {
        append("/aweme/v1/web/general/search/single/?")
        append("device_platform=webapp&aid=6383&channel=channel_pc_web")
        append("&search_channel=aweme_video_web")
        append("&enable_history=1")
        append("&keyword=").append(encode(keyword))
        append("&query_correct_type=1")
        append("&offset=").append(offset)
        append("&count=").append(count)
        append("&need_filter_settings=1")
        append("&list_type=single")
        append("&is_filter_search=0&sort_type=0&publish_time=0")
        if (searchId.isNotBlank()) {
            append("&search_id=").append(encode(searchId))
        }
    }

    private fun buildFeedScript(requestId: String, refreshIndex: Int): String {
        val quotedId = JSONObject.quote(requestId)
        val path = "/aweme/v1/web/tab/feed/" +
            "?device_platform=webapp&aid=6383&channel=channel_pc_web" +
            "&count=10&refresh_index=$refreshIndex"
        return """
            (async function() {
              try {
                const res = await fetch(${JSONObject.quote(path)}, {method: 'GET', credentials: 'include', cache: 'no-store'});
                const text = await res.text();
                if (!res.ok) throw new Error('HTTP ' + res.status);
                if (!text || !text.trim()) throw new Error('接口返回为空，请稍后重试');
                const data = JSON.parse(text);
                $JS_VIDEO_HELPERS
                const list = Array.isArray(data.aweme_list)
                  ? data.aweme_list.filter(function(x) { return x && x.media_type === 4 && x.video; }).map(compactVideo)
                  : [];
                window.DouyinMiuixBridge.onResult($quotedId, JSON.stringify({
                  status: Number(data.status_code) || 0,
                  hasMore: !!data.has_more,
                  nextCursor: Number(data.max_cursor) || 0,
                  videos: list
                }));
              } catch (e) {
                window.DouyinMiuixBridge.onError($quotedId, String(e && e.message ? e.message : e));
              }
            })();
        """.trimIndent()
    }

    private fun buildVideoListScript(requestId: String, path: String): String {
        val quotedId = JSONObject.quote(requestId)
        return """
            (async function() {
              try {
                const res = await fetch(${JSONObject.quote(path)}, {method: 'GET', credentials: 'include', cache: 'no-store'});
                const text = await res.text();
                if (!res.ok) throw new Error('HTTP ' + res.status);
                if (!text || !text.trim()) throw new Error('接口返回为空，请稍后重试');
                const data = JSON.parse(text);
                $JS_VIDEO_HELPERS
                const list = Array.isArray(data.aweme_list)
                  ? data.aweme_list.filter(function(x) { return x && x.media_type === 4 && x.video; }).map(compactVideo)
                  : [];
                window.DouyinMiuixBridge.onResult($quotedId, JSON.stringify({
                  status: Number(data.status_code) || 0,
                  hasMore: !!data.has_more,
                  nextCursor: Number(data.max_cursor) || 0,
                  videos: list
                }));
              } catch (e) {
                window.DouyinMiuixBridge.onError($quotedId, String(e && e.message ? e.message : e));
              }
            })();
        """.trimIndent()
    }

    private fun buildSearchScript(
        requestId: String,
        path: String,
        offset: Int,
        referrer: String,
    ): String {
        val quotedId = JSONObject.quote(requestId)
        return """
            (async function() {
              try {
                const res = await fetch(${JSONObject.quote(path)}, {method: 'GET', credentials: 'include', cache: 'no-store', referrer: ${JSONObject.quote(referrer)}});
                const text = await res.text();
                if (!res.ok) throw new Error('HTTP ' + res.status);
                if (!text || !text.trim()) throw new Error('接口返回为空，请稍后重试');
                const data = JSON.parse(text);
                $JS_VIDEO_HELPERS
                const raw = Array.isArray(data.data)
                  ? data.data
                  : (data.data && Array.isArray(data.data.data) ? data.data.data : []);
                const list = [];
                for (var i = 0; i < raw.length; i++) {
                  var item = raw[i] || {};
                  var x = item.aweme_info || item.awemeInfo || null;
                  if (x && x.media_type === 4 && x.video) {
                    list.push(compactVideo(x));
                  }
                }
                var extra = data.extra || {};
                var total = nv(data.total);
                if (!total) total = nv(extra.total);
                var searchId = nm(data.search_id);
                if (!searchId) searchId = nm(extra.search_id);
                var nil = data.search_nil_info || {};
                var verifyRequired = nm(nil.search_nil_type) === "verify_check";
                window.DouyinMiuixBridge.onResult($quotedId, JSON.stringify({
                  status: Number(data.status_code) || 0,
                  error: nm(data.status_msg),
                  verifyRequired: verifyRequired,
                  hasMore: !!data.has_more && raw.length > 0,
                  nextOffset: $offset + raw.length,
                  searchId: searchId,
                  total: total,
                  videos: list
                }));
              } catch (e) {
                window.DouyinMiuixBridge.onError($quotedId, String(e && e.message ? e.message : e));
              }
            })();
        """.trimIndent()
    }

    private fun buildCommentsScript(
        requestId: String,
        path: String,
        referrer: String? = null,
    ): String {
        val quotedId = JSONObject.quote(requestId)
        val options = if (referrer.isNullOrBlank()) {
            "{method: 'GET', credentials: 'include', cache: 'no-store'}"
        } else {
            "{method: 'GET', credentials: 'include', cache: 'no-store', " +
                "referrer: ${JSONObject.quote(referrer)}}"
        }
        return """
            (async function() {
              try {
                const res = await fetch(${JSONObject.quote(path)}, $options);
                const text = await res.text();
                if (!res.ok) throw new Error('HTTP ' + res.status);
                if (!text || !text.trim()) throw new Error('接口返回为空，请稍后重试');
                const data = JSON.parse(text);
                function firstAvatar(o) {
                  try {
                    var l = o && o.url_list;
                    if (l && l.length) {
                      for (var i = 0; i < l.length; i++) {
                        if (String(l[i]).indexOf('https://') === 0) return String(l[i]);
                      }
                    }
                  } catch (e) {}
                  return '';
                }
                function nm(v) { return v === null || v === undefined ? '' : String(v); }
                function nv(v) { var n = Number(v); return isFinite(n) ? n : 0; }
                function mapComment(c, allowPreview) {
                  var u = c.user || {};
                  var preview = null;
                  if (allowPreview && c.reply_comment) {
                    preview = mapComment(c.reply_comment, false);
                  }
                  return {
                    cid: nm(c.cid),
                    text: nm(c.text),
                    createTime: nv(c.create_time),
                    diggCount: nv(c.digg_count),
                    replyCount: nv(c.reply_comment_total),
                    isLiked: !!c.user_digged,
                    author: nm(u.nickname),
                    avatarUrl: firstAvatar(u.avatar_thumb),
                    authorSecUid: nm(u.sec_uid),
                    authorUid: nm(u.uid),
                    replyPreview: preview
                  };
                }
                const list = Array.isArray(data.comments) ? data.comments.map(function(c) {
                  return mapComment(c, true);
                }) : [];
                window.DouyinMiuixBridge.onResult($quotedId, JSON.stringify({
                  status: Number(data.status_code) || 0,
                  error: nm(data.status_msg),
                  cursor: nv(data.cursor),
                  hasMore: !!data.has_more,
                  total: nv(data.total),
                  comments: list
                }));
              } catch (e) {
                window.DouyinMiuixBridge.onError($quotedId, String(e && e.message ? e.message : e));
              }
            })();
        """.trimIndent()
    }

    private fun buildRawGetScript(requestId: String, path: String): String {
        val quotedId = JSONObject.quote(requestId)
        return """
            (async function() {
              try {
                const res = await fetch(${JSONObject.quote(path)}, {method: 'GET', credentials: 'include', cache: 'no-store'});
                const text = await res.text();
                if (!res.ok) throw new Error('HTTP ' + res.status);
                if (!text || !text.trim()) throw new Error('接口返回为空，请稍后重试');
                JSON.parse(text);
                window.DouyinMiuixBridge.onResult($quotedId, text);
              } catch (e) {
                window.DouyinMiuixBridge.onError($quotedId, String(e && e.message ? e.message : e));
              }
            })();
        """.trimIndent()
    }

    private fun buildFormPostScript(requestId: String, path: String, form: String): String {
        val quotedId = JSONObject.quote(requestId)
        return """
            (async function() {
              try {
                const res = await fetch(${JSONObject.quote(path)}, {
                  method: 'POST',
                  credentials: 'include',
                  cache: 'no-store',
                  headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                  body: ${JSONObject.quote(form)}
                });
                const text = await res.text();
                if (!res.ok) throw new Error('HTTP ' + res.status);
                if (!text || !text.trim()) throw new Error('接口返回为空，请稍后重试');
                JSON.parse(text);
                window.DouyinMiuixBridge.onResult($quotedId, text);
              } catch (e) {
                window.DouyinMiuixBridge.onError($quotedId, String(e && e.message ? e.message : e));
              }
            })();
        """.trimIndent()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun log(message: String) {
        Log.d(TAG, message)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(id: String, payload: String) {
            val hadPending = pending.containsKey(id)
            Log.d(TAG, "bridge result id=$id hadPending=$hadPending len=${payload.length}")
            pending.remove(id)?.complete(payload)
        }

        @JavascriptInterface
        fun onError(id: String, message: String) {
            val hadPending = pending.containsKey(id)
            Log.d(TAG, "bridge error id=$id hadPending=$hadPending message=$message")
            pending.remove(id)?.completeExceptionally(
                FeedException(message.takeIf { it.isNotBlank() } ?: "抖音接口请求失败"),
            )
        }
    }

    companion object {
        private const val TAG = "DouyinWebSigner"
        private const val BRIDGE_NAME = "DouyinMiuixBridge"
        private const val COOKIE_URL = "https://www.douyin.com"
        private const val PAGE_LOAD_TIMEOUT_MS = 20_000L
        private const val COOKIE_CLEAR_TIMEOUT_MS = 3_000L
        private const val RELOAD_INTERVAL_MS = 4_000L
        private const val SIGNATURE_WARMUP_MS = 2_500L
        private const val REQUEST_TIMEOUT_MS = 15_000L
        private const val SELF_TIMEOUT_MS = 30_000L
        private const val RETRY_DELAY_MS = 1_500L
        private const val MAX_FETCH_ATTEMPTS = 4
        private const val SEARCH_PAGE_SIZE = 20

        private const val JS_VIDEO_HELPERS = """
            function nm(v) { return v === null || v === undefined ? '' : String(v); }
            function nv(v) { var n = Number(v); return isFinite(n) ? n : 0; }
            function firstUrl(o) {
              try {
                var l = o && o.url_list;
                if (l && l.length) {
                  for (var i = 0; i < l.length; i++) {
                    if (String(l[i]).indexOf('https://') === 0) return String(l[i]);
                  }
                }
              } catch (e) {}
              return '';
            }
            function playUrl(v) {
              try {
                var l = v.play_addr && v.play_addr.url_list;
                if (l && l.length) {
                  for (var i = 0; i < l.length; i++) {
                    if (String(l[i]).indexOf('/aweme/v1/play/') >= 0) return String(l[i]);
                  }
                  for (var j = 0; j < l.length; j++) {
                    if (String(l[j]).indexOf('https://') === 0) return String(l[j]);
                  }
                }
              } catch (e) {}
              return '';
            }
            function compactVideo(x) {
              var au = x.author || {};
              var st = x.statistics || {};
              var v = x.video || {};
              var mu = x.music || {};
              return {
                id: nm(x.aweme_id),
                desc: nm(x.desc),
                author: nm(au.nickname),
                authorSecUid: nm(au.sec_uid),
                authorUid: nm(au.uid),
                avatarUrl: firstUrl(au.avatar_thumb),
                videoUrl: playUrl(v),
                coverUrl: firstUrl(v.cover),
                durationMs: nv(v.duration),
                width: nv(v.width),
                height: nv(v.height),
                digg: nv(st.digg_count),
                comment: nv(st.comment_count),
                share: nv(st.share_count),
                music: nm(mu.title),
                awemeType: nv(x.aweme_type),
                isLiked: !!x.user_digged
              };
            }
        """.trimIndent()
    }
}
