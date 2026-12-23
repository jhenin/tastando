package com.extra.han.musictouch

import java.util.Properties

/** A published version of the app, as `version.properties` beside the APK describes it. */
data class Release(val code: Int, val name: String) {
    companion object {
        /** Null for anything else, such as the sign-in page of a public Wi-Fi. */
        fun parse(text: String): Release? {
            val p = try { Properties().apply { load(text.reader()) } } catch (_: IllegalArgumentException) { return null }
            return Release(p.getProperty("versionCode")?.trim()?.toIntOrNull() ?: return null, p.getProperty("versionName")?.trim() ?: return null)
        }
    }
}
