package com.tedangi.douyinmiuix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tedangi.douyinmiuix.data.DouyinAccount
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
internal fun SettingsScreen(
    accounts: List<DouyinAccount>,
    activeAccountId: String?,
    isLoggedIn: Boolean,
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    onSelectAccount: (DouyinAccount?) -> Unit,
    onDeleteAccount: (DouyinAccount) -> Unit,
) {
    val activeAccount = accounts.firstOrNull { it.id == activeAccountId }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppBackHeader(title = "设置", onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(8.dp))
                SettingsSectionTitle("当前身份")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(AppSurface)
                        .padding(16.dp),
                ) {
                    Column {
                        Text(
                            text = activeAccount?.nickname?.ifBlank { "抖音账号" } ?: "匿名游客",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = when {
                                activeAccount == null -> "未登录 · 使用游客会话浏览推荐"
                                isLoggedIn -> "已登录 · 推荐流使用此账号"
                                else -> "登录状态可能已失效 · 推荐流可能回退匿名"
                            },
                            color = if (activeAccount != null && isLoggedIn) AppAccent else AppMuted,
                            fontSize = 13.sp,
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))
                SettingsSectionTitle("账号")
                if (accounts.isEmpty()) {
                    Text(
                        text = "还没有保存的账号。登录后可以在这里管理多个账号。",
                        color = AppMuted,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                } else {
                    accounts.forEach { account ->
                        AccountRow(
                            account = account,
                            isActive = account.id == activeAccountId,
                            onClick = { onSelectAccount(account) },
                            onDelete = { onDeleteAccount(account) },
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                AnonymousRow(
                    isActive = activeAccountId == null,
                    onClick = { onSelectAccount(null) },
                )

                Spacer(Modifier.height(22.dp))
                Button(
                    onClick = onAddAccount,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(text = "登录新账号", fontSize = 16.sp)
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    text = "Cookie 仅保存在本机。切换账号后推荐流会重新加载；所选账号登录失效或没有账号时，会回退到匿名会话。",
                    color = AppMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "登录与人机验证在内嵌网页中完成，验证码会按抖音页面要求在网页内显示。",
                    color = AppMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        color = AppMuted,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
    )
}

@Composable
private fun AccountRow(
    account: DouyinAccount,
    isActive: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppSurface)
            .then(
                if (isActive) Modifier.border(1.dp, AppAccent, shape) else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(
            url = account.avatarUrl,
            name = account.nickname,
            size = 46.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.nickname.ifBlank { "抖音账号" },
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = if (account.uid.isNotBlank()) {
                    "抖音号 ${account.uid}"
                } else {
                    "sec_uid ${account.secUid.take(14)}…"
                },
                color = AppMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isActive) {
            Text(
                text = "当前使用",
                color = AppAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                contentDescription = "删除账号",
                modifier = Modifier.size(20.dp),
                tint = AppMuted,
            )
        }
    }
}

@Composable
private fun AnonymousRow(
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppSurface)
            .then(
                if (isActive) Modifier.border(1.dp, AppAccent, shape) else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(23.dp))
                .background(AppSurfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "游",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "匿名游客",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "不发送已保存的登录 Cookie",
                color = AppMuted,
                fontSize = 12.sp,
            )
        }
        if (isActive) {
            Text(
                text = "当前使用",
                color = AppAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
