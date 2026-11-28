/*
 * Haven Mobile, based on Zalith Launcher 2
 * Copyright (C) 2026 Haven Client
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.movtery.zalithlauncher.haven

import android.content.Context
import android.os.Build
import com.movtery.zalithlauncher.context.GlobalContext
import java.io.File

/**
 * MobileGlues is picked by itself on GLES 3.2 phones, but older drivers (Samsung Mali on Android 11, A30s/A50) freeze
 * on the loading screen or crash with it. Android 11 and older keep the old default, and a phone where an automatic
 * MobileGlues start never got past loading falls back to it for good. Only the automatic pick: a renderer the player
 * chose is never touched.
 */
object HavenRenderGuard {
    /** lines the game logs once it has finished loading textures, so the renderer worked */
    private val LOADED = Regex("-atlas|Sound engine started")
    /** a crash the error screen already reported */
    private val CRASHED = Regex("Crash report saved|hs_err_pid|Exception in thread \"main\"")

    // the game runs in its own process (":game"): read the file again each time instead of a cached copy
    @Suppress("DEPRECATION")
    private fun prefs() = GlobalContext.getSharedPreferences("haven", Context.MODE_PRIVATE or Context.MODE_MULTI_PROCESS)

    /**
     * Looks at how the last start went. A game that never finished loading and didn't crash either froze (the
     * player had to close it): that goes to the crash reports with its log, since a freeze sends nothing by itself.
     * An automatic MobileGlues start that froze makes this phone fall back for good. [report] false: the game
     * exited by itself (a crash already has its own report), so it didn't freeze.
     */
    fun settle(report: Boolean = true) {
        val p = prefs()
        val marker = p.getString("mg_try", null) ?: return
        p.edit().remove("mg_try").apply()
        val parts = marker.split('|')
        val log = File(parts[0])
        val since = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val auto = parts.getOrNull(2) == "auto"
        val text = if (log.lastModified() >= since) runCatching { log.readText() }.getOrDefault("") else ""
        val ok = LOADED.containsMatchIn(text)
        if (auto) p.edit().putBoolean(if (ok) "mg_ok" else "mg_failed", true).apply()
        if (report && !ok && !CRASHED.containsMatchIn(text)) runCatching {
            val what = parts.getOrNull(3).orEmpty()
            HavenCrash.game(GlobalContext, log, "Takıldı: oyun yüklemeyi bitiremedi ($what)" + if (text.isEmpty()) ", günlük yok" else "")
        }
    }

    /** May MobileGlues be the automatic renderer here? */
    fun mobileGluesAllowed(): Boolean {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) return false
        settle()
        return !prefs().getBoolean("mg_failed", false)
    }

    /** A game is about to start: [settle] checks on the next launch whether it loaded. */
    fun started(log: File, renderer: String, mc: String, autoMobileGlues: Boolean) {
        val p = prefs()
        val auto = if (autoMobileGlues && !p.getBoolean("mg_ok", false)) "auto" else ""
        p.edit().putString("mg_try", "${log.absolutePath}|${System.currentTimeMillis()}|$auto|$renderer, MC $mc").commit()
    }
}
