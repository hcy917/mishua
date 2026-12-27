package com.tedangi.douyinmiuix.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class DouyinAccount(
    val id: String,
    val uid: String,
    val secUid: String,
    val nickname: String,
    val avatarUrl: String,
    val cookies: String,
) {
    companion object {
        fun fromProfile(profile: AuthorProfile, cookies: String): DouyinAccount {
            val id = profile.uid
                .ifBlank { profile.secUid }
                .ifBlank { profile.nickname }
                .ifBlank { "account-${System.currentTimeMillis()}" }
            return DouyinAccount(
                id = id,
                uid = profile.uid,
                secUid = profile.secUid,
                nickname = profile.nickname,
                avatarUrl = profile.avatarUrl,
                cookies = cookies,
            )
        }
    }
}

class AccountStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("douyin_accounts", Context.MODE_PRIVATE)

    fun loadAccounts(): List<DouyinAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<DouyinAccount>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id")
                if (id.isBlank()) continue
                result += DouyinAccount(
                    id = id,
                    uid = item.optString("uid"),
                    secUid = item.optString("secUid"),
                    nickname = item.optString("nickname"),
                    avatarUrl = item.optString("avatarUrl"),
                    cookies = item.optString("cookies"),
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadActiveId(): String? = prefs.getString(KEY_ACTIVE_ID, null)

    fun save(accounts: List<DouyinAccount>, activeId: String?) {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(
                JSONObject().apply {
                    put("id", account.id)
                    put("uid", account.uid)
                    put("secUid", account.secUid)
                    put("nickname", account.nickname)
                    put("avatarUrl", account.avatarUrl)
                    put("cookies", account.cookies)
                },
            )
        }
        prefs.edit()
            .putString(KEY_ACCOUNTS, array.toString())
            .putString(KEY_ACTIVE_ID, activeId)
            .apply()
    }

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_ACTIVE_ID = "active_id"
    }
}
