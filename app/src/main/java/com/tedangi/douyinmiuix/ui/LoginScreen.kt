package com.tedangi.douyinmiuix.ui

import android.annotation.SuppressLint
import android.net.http.SslError
import android.util.Log
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.tedangi.douyinmiuix.data.AuthorProfile
import com.tedangi.douyinmiuix.data.DOUYIN_DESKTOP_USER_AGENT
import com.tedangi.douyinmiuix.data.hasDouyinLoginCookie
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import kotlin.coroutines.resume

private const val LOGIN_TAG = "LoginScreen"
private const val LOGIN_URL = "https://www.douyin.com/"
private val LOGIN_COOKIE_NAMES = setOf("sessionid", "sessionid_ss", "sid_tt")

/**
 * Only the actual login cookies identify a new login attempt. Douyin rotates
 * other cookies (for example ttwid) while a session is being established; those
 * changes must not reset the verification retry counter.
 */
private fun loginCookieIdentity(cookie: String): String {
    return cookie.split(';')
        .map { it.trim() }
        .filter { part ->
            part.substringBefore('=', "").trim() in LOGIN_COOKIE_NAMES
        }
        .sorted()
        .joinToString(";")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LoginScreen(
    onCancel: () -> Unit,
    onVerify: suspend (String) -> AuthorProfile?,
    onSuccess: (String, AuthorProfile) -> Unit,
) {
    val context = LocalContext.current
    val cookieManager = remember { CookieManager.getInstance() }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    var webReady by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val currentOnVerify by rememberUpdatedState(onVerify)
    val currentOnSuccess by rememberUpdatedState(onSuccess)

    BackHandler {
        onCancel()
    }

    LaunchedEffect(Unit) {
        cookieManager.setAcceptCookie(true)
        val cleared = withTimeoutOrNull(1_500L) {
            suspendCancellableCoroutine<Unit> { continuation ->
                cookieManager.removeAllCookies {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            }
        }
        if (cleared == null) {
            Log.w(LOGIN_TAG, "removeAllCookies callback timed out; continuing with login page")
        }
        WebStorage.getInstance().deleteAllData()
        cookieManager.flush()
        webReady = true
    }

    LaunchedEffect(webReady) {
        if (!webReady) return@LaunchedEffect
        var lastAttemptIdentity: String? = null
        var attemptsForIdentity = 0
        while (isActive) {
            delay(1_200)
            if (verifying) continue
            val cookie = cookieManager.getCookie(LOGIN_URL).orEmpty()
            if (!hasDouyinLoginCookie(cookie)) {
                lastAttemptIdentity = null
                attemptsForIdentity = 0
                continue
            }
            val identity = loginCookieIdentity(cookie)
            if (identity != lastAttemptIdentity) {
                lastAttemptIdentity = identity
                attemptsForIdentity = 0
            }
            if (attemptsForIdentity >= 3) continue

            verifying = true
            statusMessage = "正在确认登录状态…"
            var profile: AuthorProfile? = null
            var verifyError: Exception? = null
            try {
                profile = currentOnVerify(cookie)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                verifyError = error
            }
            verifying = false
            if (profile != null) {
                // The hidden signer may have refreshed cookies while validating;
                // save the latest jar rather than the snapshot that triggered this.
                val latestCookie = cookieManager.getCookie(LOGIN_URL).orEmpty().ifBlank { cookie }
                currentOnSuccess(latestCookie, profile)
                return@LaunchedEffect
            }
            if (verifyError != null) {
                Log.w(
                    LOGIN_TAG,
                    "login verify failed: ${verifyError.message ?: verifyError.javaClass.simpleName}",
                )
            } else {
                Log.w(LOGIN_TAG, "login verify returned no profile")
            }
            attemptsForIdentity++
            statusMessage = if (attemptsForIdentity >= 3) {
                "登录状态校验未通过，请取消后重试。"
            } else {
                "正在等待登录完成，请继续在页面中验证。"
            }
            delay(2_000)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewHolder[0]?.let { webView ->
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.removeAllViews()
                webView.destroy()
                webViewHolder[0] = null
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppBackHeader(title = "登录抖音", onBack = onCancel)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
            ) {
                if (!webReady) {
                    AppLoadingScreen("正在准备登录环境")
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.mediaPlaybackRequiresUserGesture = false
                                settings.userAgentString = DOUYIN_DESKTOP_USER_AGENT
                                cookieManager.setAcceptCookie(true)
                                cookieManager.setAcceptThirdPartyCookies(this, true)
                                webViewClient = object : WebViewClient() {
                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler,
                                        error: SslError?,
                                    ) {
                                        handler.cancel()
                                    }
                                }
                                webChromeClient = WebChromeClient()
                                webViewHolder[0] = this
                                loadUrl(LOGIN_URL)
                            }
                        },
                    )
                }

                if (verifying) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.62f))
                            .clickable(onClick = {}),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(
                                progress = null,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                    foregroundColor = Color.White,
                                    backgroundColor = Color.White.copy(alpha = 0.18f),
                                ),
                                strokeWidth = 3.dp,
                                size = 44.dp,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "正在确认登录状态…",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            Text(
                text = statusMessage ?: "登录成功后会自动保存账号；滑块验证码和人机验证会在上方网页中显示。",
                color = AppMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}
