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

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.movtery.zalithlauncher.BuildConfig
import com.movtery.zalithlauncher.context.GlobalContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Haven gold on the phone, like Haven Client on the PC: while the game runs, the same presence poll the desktop
 * sends every few seconds ("playing") pays a gold a minute, and the first minute of a day pays the daily reward
 * that grows for every day in a row (site HavenRepository::earn). Friends also see the player online. Only for a
 * Haven account (Google sign-in wrote `.haven-token`).
 */
object HavenGold {
    private const val API = "https://havenclient.net/lol/api/companion/v1"
    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()

    private fun token(): String? =
        runCatching { File(GlobalContext.filesDir, ".haven-token").readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun get(url: String, token: String): JSONObject? = runCatching {
        client.newCall(
            Request.Builder().url(url).header("X-Nexus-Token", token).header("User-Agent", "HavenMobile/${BuildConfig.VERSION_NAME}").build()
        ).execute().use { r -> if (r.code == 401) JSONObject().put("ok", false).put("signedOut", true) else JSONObject(r.body.string()) }
    }.getOrNull()

    /**
     * Called in the game's process as it starts: polls once a minute for as long as that process lives (the site
     * counts the time between two polls up to 90 s). [game] is what friends see ("Minecraft 1.21.11").
     */
    fun startPlaying(game: String) {
        val token = token() ?: return
        Thread({
            val main = Handler(Looper.getMainLooper())
            while (true) {
                val url = "$API/social/poll".toHttpUrl().newBuilder()
                    .addQueryParameter("status", "playing")
                    .addQueryParameter("fresh", "1")
                    .addQueryParameter("detail", "Haven Mobile")
                    .addQueryParameter("game", game.take(64))
                    .build().toString()
                val r = get(url, token)
                if (r?.optBoolean("signedOut") == true) return@Thread
                r?.optJSONObject("daily")?.let { d ->
                    val gold = d.optInt("gold")
                    val streak = d.optInt("streak")
                    if (gold > 0) main.post {
                        Toast.makeText(
                            GlobalContext,
                            "Günlük ödül: +$gold gold · " + if (streak > 1) "$streak gündür üst üste oynuyorsun" else "yarın da oynarsan ödül büyür",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                Thread.sleep(60_000)
            }
        }, "HavenGold").apply { isDaemon = true }.start()
    }

    data class Wallet(val gold: Int, val streak: Int, val today: Int, val cap: Int)

    /** Gold, the day streak and today's gold for the home page; null without a Haven account or connection. */
    fun wallet(): Wallet? {
        val token = token() ?: return null
        val r = get("$API/haven/wallet", token)?.takeIf { it.optBoolean("ok") } ?: return null
        return Wallet(r.optInt("gold"), r.optInt("streak"), r.optInt("today"), r.optInt("cap"))
    }
}
