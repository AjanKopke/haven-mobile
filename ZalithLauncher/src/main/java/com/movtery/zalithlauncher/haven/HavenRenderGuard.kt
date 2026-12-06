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

import android.app.ActivityManager
import android.app.ApplicationExitInfo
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
     * A game that loaded and then vanished without a crash log was closed by Android: that is reported too, and
     * [takeMessage] tells the player why.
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
        if (!report || !ok || CRASHED.containsMatchIn(text)) return
        val (why, memory) = killedBy(since) ?: return
        runCatching { HavenCrash.game(GlobalContext, log, "Kapatıldı: Android oyunu durdurdu ($why, ${parts.getOrNull(3).orEmpty()})") }
        val say = if (memory) "Oyun geçen sefer telefonun belleği yetmediği için Android tarafından kapatıldı. " +
            "Ağır modları (Iris, shader, Litematica gibi) ve kaynak paketlerini azalt, görüş mesafesini düşür ve oynarken diğer uygulamaları kapat."
        else "Oyun geçen sefer Android tarafından kapatıldı ($why). Sorunu inceliyoruz."
        p.edit().putString("kill_msg", say).apply()
    }

    /** What [settle] found to tell the player about the last game, once. */
    fun takeMessage(): String? = prefs().run { getString("kill_msg", null)?.also { edit().remove("kill_msg").apply() } }

    /**
     * Why Android ended the last game process ([ApplicationExitInfo], Android 11+): the reason in words and whether
     * it was for memory. Null for a normal exit, the player swiping it away, or an older Android.
     */
    private fun killedBy(since: Long): Pair<String, Boolean>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val am = GlobalContext.getSystemService(ActivityManager::class.java) ?: return null
        val e = am.getHistoricalProcessExitReasons(GlobalContext.packageName, 0, 10)
            .firstOrNull { it.processName.endsWith(":game") && it.timestamp >= since } ?: return null
        val mb = "${e.pss / 1024} MB"
        val desc = e.description?.takeIf { it.isNotBlank() }?.take(80)?.let { ", $it" }.orEmpty()
        return when (e.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "bellek yetmedi, $mb$desc" to true
            // phones that can't report a low-memory kill show it as SIGKILL
            // Samsung's killer sends 34 instead (A30s: 1.3-1.7 GB of 3.7 GB, each time on a resource reload), so a
            // game holding over a third of the phone's RAM also counts as memory
            ApplicationExitInfo.REASON_SIGNALED -> "sinyal ${e.status}, $mb$desc" to
                (e.status == 9 || e.pss * 1024 * 3 > ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem)
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "yerel çökme, $mb$desc" to false
            ApplicationExitInfo.REASON_ANR -> "yanıt vermedi, $mb$desc" to false
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "çok kaynak kullandı, $mb$desc" to true
            ApplicationExitInfo.REASON_OTHER -> "başka sebep, $mb$desc" to false
            else -> null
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
