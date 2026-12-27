package com.tedangi.douyinmiuix.ui

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tedangi.douyinmiuix.data.AccountStore
import com.tedangi.douyinmiuix.data.AuthorProfile
import com.tedangi.douyinmiuix.data.DouyinAccount
import com.tedangi.douyinmiuix.data.DouyinWebSigner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class AppRoute {
    Home,
    Search,
    SearchVideos,
    Settings,
    Login,
    Author,
    AuthorVideos,
}

private data class AuthorTarget(
    val secUid: String,
    val nickname: String,
    val avatarUrl: String,
)

private suspend fun switchAndFetch(
    signer: DouyinWebSigner,
    cookieHeader: String?,
    adoptCurrentCookies: Boolean = false,
): AuthorProfile? {
    return try {
        if (adoptCurrentCookies) {
            signer.adoptCurrentSession()
        } else {
            signer.switchSession(cookieHeader)
        }
        if (cookieHeader.isNullOrBlank()) null else signer.fetchSelf()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("AppRoot", "switchAndFetch failed: ${e.message}")
        null
    }
}

@Composable
internal fun AppRoot() {
    val context = LocalContext.current
    val signer = remember {
        DouyinWebSigner(requireNotNull(context.findActivity()) { "AppRoot requires an Activity" })
    }
    val store = remember(context) { AccountStore(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var accounts by remember { mutableStateOf<List<DouyinAccount>>(emptyList()) }
    var activeAccountId by remember { mutableStateOf<String?>(null) }
    var sessionAccountId by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf(false) }
    var sessionVersion by remember { mutableIntStateOf(0) }
    var route by remember { mutableStateOf(AppRoute.Home) }
    var loginReturnRoute by remember { mutableStateOf(AppRoute.Home) }
    var authorTarget by remember { mutableStateOf<AuthorTarget?>(null) }
    var authorInitialPage by remember { mutableIntStateOf(0) }
    var authorOpenPending by remember { mutableStateOf(false) }
    var authorReturnRoute by remember { mutableStateOf(AppRoute.Home) }
    var searchInitialPage by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var switching by remember { mutableStateOf(false) }

    // Keep the author state inside composition so Compose owns its lifecycle and
    // starts loading after the author UI has been composed.
    val authorState = remember(signer, scope, authorTarget) {
        authorTarget?.let { target ->
            AuthorFeedState(
                signer = signer,
                scope = scope,
                secUid = target.secUid,
                initialNickname = target.nickname,
                initialAvatarUrl = target.avatarUrl,
            )
        }
    }
    LaunchedEffect(authorState) {
        authorState?.loadInitial()
    }
    val authorLoadComplete = authorState?.initialLoadComplete == true
    LaunchedEffect(authorState, authorOpenPending, authorLoadComplete) {
        if (authorOpenPending && authorState != null && authorLoadComplete) {
            authorOpenPending = false
            route = AppRoute.Author
        }
    }
    DisposableEffect(authorState) {
        onDispose {
            authorState?.dispose()
        }
    }

    val searchState = remember(signer, scope, sessionAccountId, loggedIn) {
        SearchState(signer, scope)
    }
    DisposableEffect(searchState) {
        onDispose {
            searchState.dispose()
        }
    }

    fun disposeAuthor() {
        authorOpenPending = false
        authorTarget = null
        authorInitialPage = 0
    }

    fun launchSessionSwitch(
        account: DouyinAccount?,
        clearAuthorFlow: Boolean = true,
        after: () -> Unit = {},
    ) {
        if (switching) return
        switching = true
        busy = true
        if (clearAuthorFlow) disposeAuthor()

        scope.launch {
            try {
                val cookie = account?.cookies?.takeIf { it.isNotBlank() }
                val profile = switchAndFetch(signer, cookie)
                val verified = if (account != null && profile == null) {
                    switchAndFetch(signer, null)
                    null
                } else {
                    profile
                }

                loggedIn = verified != null
                sessionAccountId = if (verified != null) account?.id else null

                if (account != null && verified != null) {
                    val verifiedProfile = verified
                    val updated = accounts.map { existing ->
                        if (existing.id == account.id) {
                            existing.copy(
                                nickname = verifiedProfile.nickname.takeIf { it.isNotBlank() }
                                    ?: existing.nickname,
                                avatarUrl = verifiedProfile.avatarUrl.takeIf { it.isNotBlank() }
                                    ?: existing.avatarUrl,
                            )
                        } else {
                            existing
                        }
                    }
                    accounts = updated
                    runCatching { store.save(updated, activeAccountId) }
                }

                sessionVersion++
                after()
            } finally {
                busy = false
                switching = false
            }
        }
    }

    LaunchedEffect(signer) {
        val loadedAccounts = store.loadAccounts()
        val storedActiveId = store.loadActiveId()
        val activeAccount = loadedAccounts.firstOrNull { it.id == storedActiveId }
        accounts = loadedAccounts
        activeAccountId = activeAccount?.id
        if (activeAccount == null && storedActiveId != null) {
            runCatching { store.save(loadedAccounts, null) }
        }
        launchSessionSwitch(activeAccount)
    }

    DisposableEffect(signer) {
        onDispose {
            signer.destroy()
        }
    }

    BackHandler(enabled = !busy && route == AppRoute.Settings) {
        route = AppRoute.Home
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
    ) {
        if (busy) {
            AppLoadingScreen("正在准备抖音会话")
        } else {
            when (route) {
                AppRoute.Home -> HomeScreen(
                    signer = signer,
                    sessionVersion = sessionVersion,
                    isLoggedIn = loggedIn,
                    onOpenSettings = {
                        authorOpenPending = false
                        disposeAuthor()
                        route = AppRoute.Settings
                    },
                    onOpenSearch = {
                        disposeAuthor()
                        route = AppRoute.Search
                    },
                    onOpenAuthor = { video ->
                        authorTarget = AuthorTarget(
                            secUid = video.authorSecUid,
                            nickname = video.author,
                            avatarUrl = video.avatarUrl,
                        )
                        authorInitialPage = 0
                        authorOpenPending = true
                        authorReturnRoute = AppRoute.Home
                    },
                    onLoginRequired = {
                        authorOpenPending = false
                        disposeAuthor()
                        loginReturnRoute = AppRoute.Home
                        route = AppRoute.Login
                    },
                )

                AppRoute.Search -> SearchScreen(
                    state = searchState,
                    isLoggedIn = loggedIn,
                    onBack = {
                        disposeAuthor()
                        route = AppRoute.Home
                    },
                    onOpenVideo = { index ->
                        searchInitialPage = index
                        route = AppRoute.SearchVideos
                    },
                    onLoginRequired = {
                        disposeAuthor()
                        loginReturnRoute = AppRoute.Search
                        route = AppRoute.Login
                    },
                )

                AppRoute.SearchVideos -> {
                    if (searchState.videos.isEmpty()) {
                        LaunchedEffect(Unit) { route = AppRoute.Search }
                        AppLoadingScreen("正在返回")
                    } else {
                        SearchVideosScreen(
                            signer = signer,
                            state = searchState,
                            initialPage = searchInitialPage,
                            isLoggedIn = loggedIn,
                            onBack = {
                                disposeAuthor()
                                route = AppRoute.Search
                            },
                            onOpenAuthor = { video ->
                                authorTarget = AuthorTarget(
                                    secUid = video.authorSecUid,
                                    nickname = video.author,
                                    avatarUrl = video.avatarUrl,
                                )
                                authorInitialPage = 0
                                authorOpenPending = true
                                authorReturnRoute = AppRoute.SearchVideos
                            },
                            onLoginRequired = {
                                disposeAuthor()
                                loginReturnRoute = AppRoute.SearchVideos
                                route = AppRoute.Login
                            },
                            onPageChanged = { searchInitialPage = it },
                        )
                    }
                }

                AppRoute.Settings -> SettingsScreen(
                    accounts = accounts,
                    activeAccountId = activeAccountId,
                    isLoggedIn = loggedIn,
                    onBack = { route = AppRoute.Home },
                    onAddAccount = {
                        loginReturnRoute = AppRoute.Settings
                        route = AppRoute.Login
                    },
                    onSelectAccount = { account ->
                        activeAccountId = account?.id
                        store.save(accounts, activeAccountId)
                        launchSessionSwitch(account) { route = AppRoute.Home }
                    },
                    onDeleteAccount = { account ->
                        val updated = accounts.filterNot { it.id == account.id }
                        accounts = updated
                        if (account.id == activeAccountId) {
                            activeAccountId = null
                            store.save(updated, null)
                            launchSessionSwitch(null)
                        } else {
                            store.save(updated, activeAccountId)
                        }
                    },
                )

                AppRoute.Login -> LoginScreen(
                    onCancel = {
                        val restoreAccount = accounts.firstOrNull { it.id == sessionAccountId }
                        launchSessionSwitch(
                            account = restoreAccount,
                            clearAuthorFlow = false,
                        ) {
                            route = loginReturnRoute
                        }
                    },
                    onVerify = { cookie ->
                        // The visible login WebView and the hidden signer share the
                        // same cookie jar. Adopt that jar instead of clearing and
                        // re-injecting cookies while the login page may still be
                        // finishing its redirects.
                        switchAndFetch(signer, cookie, adoptCurrentCookies = true)
                    },
                    onSuccess = { cookie, profile ->
                        val account = DouyinAccount.fromProfile(profile, cookie)
                        val updated = accounts.filterNot { it.id == account.id } + account
                        accounts = updated
                        activeAccountId = account.id
                        store.save(updated, account.id)

                        // onVerify already loaded the signer with this login and
                        // fetched the profile. Do not switch the session a second
                        // time here: that re-runs the slow page-load/self requests
                        // and a timeout would silently fall back to anonymous.
                        loggedIn = true
                        sessionAccountId = account.id
                        disposeAuthor()
                        sessionVersion++
                        route = if (loginReturnRoute == AppRoute.Search ||
                            loginReturnRoute == AppRoute.SearchVideos
                        ) {
                            AppRoute.Search
                        } else {
                            AppRoute.Home
                        }
                    },
                )

                AppRoute.Author -> {
                    val state = authorState
                    if (state == null) {
                        LaunchedEffect(Unit) { route = AppRoute.Home }
                        AppLoadingScreen("正在返回")
                    } else {
                        AuthorScreen(
                            state = state,
                            onBack = {
                                route = authorReturnRoute
                                disposeAuthor()
                            },
                            onOpenVideo = { index ->
                                authorInitialPage = index
                                route = AppRoute.AuthorVideos
                            },
                        )
                    }
                }

                AppRoute.AuthorVideos -> {
                    val state = authorState
                    if (state == null) {
                        LaunchedEffect(Unit) { route = AppRoute.Author }
                        AppLoadingScreen("正在返回")
                    } else {
                        AuthorVideosScreen(
                            signer = signer,
                            state = state,
                            initialPage = authorInitialPage,
                            isLoggedIn = loggedIn,
                            onBack = { route = AppRoute.Author },
                            onOpenAuthor = { route = AppRoute.Author },
                            onLoginRequired = {
                                loginReturnRoute = AppRoute.AuthorVideos
                                route = AppRoute.Login
                            },
                            onPageChanged = { authorInitialPage = it },
                        )
                    }
                }
            }
        }
    }
}
