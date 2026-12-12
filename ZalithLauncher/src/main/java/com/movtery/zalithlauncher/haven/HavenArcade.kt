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
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.movtery.zalithlauncher.context.GlobalContext
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import com.movtery.zalithlauncher.path.PathManager
import com.movtery.zalithlauncher.path.createOkHttpClientBuilder
import com.movtery.zalithlauncher.ui.activities.MainActivity
import com.movtery.zalithlauncher.viewmodel.EventViewModel
import com.movtery.zalithlauncher.viewmodel.ModpackImportOperation
import com.movtery.zalithlauncher.viewmodel.VersionNameOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.coroutines.resume

/**
 * Mini oyunlar, like Haven Client 2.0 on the PC: CurseForge maps (parkour, puzzle, lucky blocks, one block…) by
 * category. Oyna installs plain Minecraft of the map's newest release version once ("Mini oyunlar <ver>"), puts the
 * map into its saves once and opens the game inside the world (quick play, 1.20+; older ones open on the title
 * screen with the map in Tek Oyunculu).
 */
object HavenArcade {
    private const val CF = "https://api.curseforge.com/v1"
    val TABS = listOf("Popüler" to 250, "Parkur" to 251, "Bulmaca" to 252, "Macera" to 248, "Hayatta kalma" to 253)

    // the CurseForge key is added by the shared client's interceptor
    private val api by lazy { createOkHttpClientBuilder { it.callTimeout(30, TimeUnit.SECONDS) }.build() }
    private val files by lazy { createOkHttpClientBuilder { it.callTimeout(10, TimeUnit.MINUTES) }.build() }

    data class MapInfo(val id: Int, val title: String, val author: String, val downloads: Long, val image: String?, val version: String?)

    private fun json(url: String): JSONObject = api.newCall(Request.Builder().url(url).build()).execute().use { r ->
        if (!r.isSuccessful) error("CurseForge cevap vermedi (${r.code})")
        JSONObject(r.body.string())
    }

    private val RELEASE = Regex("^\\d+\\.\\d+(\\.\\d+)?$")

    fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    fun newestRelease(list: List<String>): String? = list.filter { RELEASE.matches(it) }.maxWithOrNull(::compare)

    /** On a phone the newest 1.x first: 26.x runs only with MobileGlues and not at all on 32-bit phones. */
    fun phoneVersion(list: List<String>): String? = newestRelease(list.filter { it.startsWith("1.") }) ?: newestRelease(list)

    suspend fun search(category: Int, query: String, page: Int): Pair<List<MapInfo>, Int> = withContext(Dispatchers.IO) {
        val url = "$CF/mods/search".toHttpUrl().newBuilder()
            .addQueryParameter("gameId", "432").addQueryParameter("classId", "17")
            .addQueryParameter("categoryId", category.toString()).addQueryParameter("searchFilter", query)
            .addQueryParameter("index", (page * 24).toString()).addQueryParameter("pageSize", "24")
            .addQueryParameter("sortField", "6").addQueryParameter("sortOrder", "desc")
            .build().toString()
        val r = json(url)
        val data = r.getJSONArray("data")
        val list = (0 until data.length()).map { i ->
            val m = data.getJSONObject(i)
            val idx = m.optJSONArray("latestFilesIndexes")
            val versions = (0 until (idx?.length() ?: 0)).map { idx!!.getJSONObject(it).optString("gameVersion") }
            MapInfo(
                id = m.getInt("id"),
                title = m.optString("name"),
                author = m.optJSONArray("authors")?.optJSONObject(0)?.optString("name").orEmpty(),
                downloads = m.optLong("downloadCount"),
                image = m.optJSONArray("screenshots")?.optJSONObject(0)?.optString("url")?.ifEmpty { null }
                    ?: m.optJSONObject("logo")?.optString("thumbnailUrl")?.ifEmpty { null },
                version = phoneVersion(versions)
            )
        }
        list to (r.optJSONObject("pagination")?.optInt("totalCount") ?: list.size)
    }

    private fun prefs() = GlobalContext.getSharedPreferences("haven_arcade", Context.MODE_PRIVATE)

    /**
     * Imports a Modrinth pack through Zalith's normal import and answers its "version name" question by itself
     * (a child shouldn't have to name a folder). Returns the installed version, or null if it failed or was cancelled.
     */
    suspend fun importPack(context: Context, pack: File, name: String): Version? {
        val activity = context as? MainActivity ?: return null
        val vm = activity.modpackImportViewModel
        return withContext(Dispatchers.Main) {
            if (vm.importOperation != ModpackImportOperation.None) error("Başka bir kurulum sürüyor, bitince tekrar dene")
            val answer = launch {
                snapshotFlow { vm.versionNameOperation }.collect { if (it is VersionNameOperation.Waiting) vm.confirmVersionName(name) }
            }
            try {
                suspendCancellableCoroutine { cont ->
                    vm.import(context, Uri.fromFile(pack), onStop = { if (cont.isActive) cont.resume(Unit) })
                }
            } finally {
                answer.cancel()
            }
            if (vm.importOperation !is ModpackImportOperation.Finished) return@withContext null
            // no "import finished" box to tap away: the caller goes on by itself
            vm.importOperation = ModpackImportOperation.None
            VersionsManager.waitForRefresh()
            // refresh runs after onStop: give it a moment to start before waiting on it
            repeat(20) {
                VersionsManager.versions.value.firstOrNull { it.getVersionName() == name && it.isValid() }?.let { return@withContext it }
                delay(250)
                VersionsManager.waitForRefresh()
            }
            null
        }
    }

    /** Everything up to the launch; returns the version and the world's folder name. */
    suspend fun prepare(context: Context, map: MapInfo, onStatus: (String) -> Unit): Pair<Version, String> {
        onStatus("Harita bilgisi alınıyor…")
        val (version, file) = withContext(Dispatchers.IO) {
            val data = json("$CF/mods/${map.id}/files?pageSize=50").getJSONArray("data")
            var version: String? = null
            var file: JSONObject? = null
            for (i in 0 until data.length()) {
                val f = data.getJSONObject(i)
                if (f.optBoolean("isServerPack")) continue
                val gv = f.optJSONArray("gameVersions")
                val v = phoneVersion((0 until (gv?.length() ?: 0)).map { gv!!.getString(it) }) ?: continue
                val modern = { x: String -> !x.startsWith("1.") }
                // same order as phoneVersion: any 1.x file beats a 26.x one
                val newer = version == null || (modern(version) && !modern(v)) || (modern(version) == modern(v) && compare(v, version) > 0) ||
                        (v == version && f.optString("fileDate") > file!!.optString("fileDate"))
                if (newer) { version = v; file = f }
            }
            (version ?: error("Bu haritanın hangi Minecraft sürümü için olduğu yazmıyor")) to file!!
        }

        val name = "Mini oyunlar $version"
        var game = VersionsManager.versions.value.firstOrNull { it.getVersionName() == name && it.isValid() }
        if (game == null) {
            onStatus("Minecraft $version kuruluyor…")
            val index = JSONObject()
                .put("game", "minecraft").put("formatVersion", 1).put("versionId", "mini-$version")
                .put("name", name).put("summary", "Haven Mobile · Mini oyunlar")
                .put("files", org.json.JSONArray())
                .put("dependencies", JSONObject().put("minecraft", version))
            val pack = File(PathManager.DIR_CACHE, "haven-arcade-$version.mrpack")
            withContext(Dispatchers.IO) {
                java.util.zip.ZipOutputStream(pack.outputStream().buffered()).use { zip ->
                    zip.putNextEntry(java.util.zip.ZipEntry("modrinth.index.json"))
                    zip.write(index.toString(2).toByteArray())
                    zip.closeEntry()
                }
            }
            // the import makes the new version the selected one: OYNA keeps opening the player's own profile
            val before = VersionsManager.currentVersion.value?.getVersionName()
            game = importPack(context, pack, name) ?: error("Minecraft $version kurulamadı")
            pack.delete()
            if (before != null && before != name) VersionsManager.saveCurrentVersion(before)
        }

        val key = "${map.id}@$version"
        val saves = File(game.getGameDir(), "saves")
        val known = prefs().getString(key, null)
        if (known != null && File(saves, "$known/level.dat").exists()) return game to known

        onStatus("Harita indiriliyor…")
        val world = withContext(Dispatchers.IO) {
            val id = file.getLong("id")
            val fileName = file.optString("fileName", "map.zip")
            val url = file.optString("downloadUrl").takeIf { it.startsWith("https://") }
                ?: "https://edge.forgecdn.net/files/${id / 1000}/${id % 1000}/${Uri.encode(fileName)}"
            val tmp = File(PathManager.DIR_CACHE, "haven-map-$id.zip")
            try {
                files.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) error("Harita indirilemedi (${r.code})")
                    tmp.outputStream().use { r.body.byteStream().copyTo(it) }
                }
                unpackWorld(tmp, saves, map.title) { onStatus(it) }
            } finally {
                tmp.delete()
            }
        }
        prefs().edit().putString(key, world).apply()
        return game to world
    }

    private val BAD = Regex("[<>:\"/\\\\|?*\\x00-\\x1f]")

    /** The first world (a folder with level.dat) in the zip goes into [saves] under a free name; returns that name. */
    fun unpackWorld(zip: File, saves: File, fallback: String, onStatus: (String) -> Unit = {}): String = ZipFile(zip).use { z ->
        val entries = z.entries().toList().filter { !it.isDirectory && !it.name.replace('\\', '/').contains("__MACOSX/") }
        val norm = { e: java.util.zip.ZipEntry -> e.name.replace('\\', '/') }
        // a world's root is where its level.dat sits; a level.dat deeper inside another world is part of that world
        val roots = entries.map(norm).filter { it == "level.dat" || it.endsWith("/level.dat") }
            .map { it.removeSuffix("level.dat") }.distinct()
        val root = roots.filter { r -> roots.none { o -> o != r && r.startsWith(o) } }.minByOrNull { it.length }
            ?: error("Bu dosyada Java sürümü dünyası yok")
        val clean = { n: String ->
            n.replace(Regex("§."), "").replace(BAD, "_").trimEnd('.', ' ').trim().take(60).ifEmpty { "Harita" }
        }
        val base = clean(root.trimEnd('/').substringAfterLast('/').ifEmpty { fallback })
        var name = base
        var i = 2
        while (File(saves, name).exists()) name = "$base (${i++})"
        val dir = File(saves, name)
        val todo = entries.filter { norm(it).startsWith(root) }
        try {
            todo.forEachIndexed { n, e ->
                val rel = norm(e).removePrefix(root)
                val dest = File(dir, rel)
                // zip slip: "../" and absolute paths never leave the world folder
                if (!dest.canonicalPath.startsWith(dir.canonicalPath + File.separator)) return@forEachIndexed
                dest.parentFile?.mkdirs()
                z.getInputStream(e).use { input -> dest.outputStream().use { input.copyTo(it) } }
                if (n % 50 == 0) onStatus("Harita açılıyor (${n + 1}/${todo.size})")
            }
        } catch (t: Throwable) {
            dir.deleteRecursively()
            throw t
        }
        name
    }

    fun launch(context: Context, version: Version, world: String) {
        val activity = context as? MainActivity ?: return
        if (version.getVersionInfo()?.quickPlay?.isQuickPlaySingleplayer != true) {
            Toast.makeText(context, "Bu harita eski bir sürüm için: oyun açılınca Tek Oyunculu'dan \"$world\" dünyasına gir", Toast.LENGTH_LONG).show()
        }
        activity.eventViewModel.sendEvent(EventViewModel.Event.Launch.PlaySave(version, world))
    }
}

/** The Mini oyunlar page: categories, search and the map cards, full screen above the home page. */
@Composable
fun HavenArcadeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0) }
    val maps = remember { mutableStateListOf<HavenArcade.MapInfo>() }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<Int?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(tab, query, page) {
        if (page == 0) { delay(if (query.isEmpty()) 0 else 400); maps.clear() }
        loading = true
        error = null
        try {
            val (list, count) = HavenArcade.search(HavenArcade.TABS[tab].second, query, page)
            maps.addAll(list)
            total = count
        } catch (e: Exception) {
            error = e.message ?: "Haritalar yüklenemedi, internetini kontrol et"
        } finally {
            loading = false
        }
    }

    Dialog(onDismissRequest = { if (busy == null) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mini oyunlar", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            status ?: "Haritayı seç, Oyna'ya bas: Haven doğru Minecraft'ı kurar, haritayı indirir ve seni içine sokar.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(enabled = busy == null, onClick = onDismiss) { Text("Kapat") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(HavenArcade.TABS.indices.toList()) { i ->
                            FilterChip(selected = i == tab, onClick = { tab = i; page = 0 }, label = { Text(HavenArcade.TABS[i].first) })
                        }
                    }
                    OutlinedTextField(
                        modifier = Modifier.weight(0.8f),
                        value = query, singleLine = true,
                        onValueChange = { query = it; page = 0 },
                        placeholder = { Text("Harita ara (lucky block, parkur…)") }
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        error != null && maps.isEmpty() -> Text(error!!, modifier = Modifier.align(Alignment.Center))
                        loading && maps.isEmpty() -> Text("Haritalar yükleniyor…", modifier = Modifier.align(Alignment.Center))
                        maps.isEmpty() -> Text("Bu aramaya uyan harita yok.", modifier = Modifier.align(Alignment.Center))
                        else -> LazyVerticalGrid(columns = GridCells.Adaptive(200.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(maps, key = { _, m -> m.id }) { _, m ->
                                MapCard(m, busy == m.id, enabled = busy == null) {
                                    busy = m.id
                                    scope.launch {
                                        try {
                                            val (version, world) = HavenArcade.prepare(context, m) { status = it }
                                            status = "${m.title} açılıyor…"
                                            HavenArcade.launch(context, version, world)
                                            onDismiss()
                                        } catch (e: Exception) {
                                            status = "Açılamadı: " + (e.message ?: "bilinmeyen hata")
                                        } finally {
                                            busy = null
                                        }
                                    }
                                }
                            }
                            if (maps.size < total) item(span = { GridItemSpan(maxLineSpan) }) {
                                TextButton(enabled = !loading, onClick = { page++ }) { Text(if (loading) "Yükleniyor…" else "Daha fazla") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun downloads(n: Long) = when {
    n >= 1_000_000 -> "%.1f milyon indirme".format(java.util.Locale.ROOT, n / 1e6).replace('.', ',')
    n >= 1_000 -> "${n / 1000} bin indirme"
    else -> "$n indirme"
}

@Composable
private fun MapCard(m: HavenArcade.MapInfo, working: Boolean, enabled: Boolean, onPlay: () -> Unit) {
    Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        AsyncImage(
            model = m.image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        )
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(m.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(m.version?.let { "Minecraft $it" }, downloads(m.downloads)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
            )
            Button(modifier = Modifier.fillMaxWidth(), enabled = enabled && m.version != null, onClick = onPlay) {
                Text(if (working) "Hazırlanıyor…" else "Oyna")
            }
        }
    }
}
