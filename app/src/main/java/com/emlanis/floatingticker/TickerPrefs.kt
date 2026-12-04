package com.emlanis.floatingticker

import android.content.Context

object TickerPrefs {
    private const val PREFS_NAME = "emlanis_ticker_prefs"
    private const val KEY_URL = "dashboard_url"
    private const val KEY_X = "overlay_x"
    private const val KEY_Y = "overlay_y"
    private const val KEY_AUTH_USER = "http_auth_user"
    private const val KEY_AUTH_PASS = "http_auth_pass"

    fun getUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_URL, context.getString(R.string.default_url))
            ?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.default_url)
    }

    fun setUrl(context: Context, url: String) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) {
            url.trim()
        } else {
            "https://${url.trim()}"
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URL, normalized)
            .apply()
    }

    fun getOverlayPosition(context: Context): Pair<Int, Int> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Pair(prefs.getInt(KEY_X, 24), prefs.getInt(KEY_Y, 180))
    }

    fun saveOverlayPosition(context: Context, x: Int, y: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_X, x)
            .putInt(KEY_Y, y)
            .apply()
    }

    fun getAuthCredentials(context: Context): Pair<String, String>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val user = prefs.getString(KEY_AUTH_USER, null)
        val pass = prefs.getString(KEY_AUTH_PASS, null)
        return if (!user.isNullOrEmpty() && pass != null) Pair(user, pass) else null
    }

    fun saveAuthCredentials(context: Context, username: String, password: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUTH_USER, username)
            .putString(KEY_AUTH_PASS, password)
            .apply()
    }

    fun clearAuthCredentials(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AUTH_USER)
            .remove(KEY_AUTH_PASS)
            .apply()
    }
}
