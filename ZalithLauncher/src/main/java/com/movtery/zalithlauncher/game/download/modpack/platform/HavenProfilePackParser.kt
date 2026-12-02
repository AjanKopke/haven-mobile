package com.movtery.zalithlauncher.game.download.modpack.platform

import com.movtery.zalithlauncher.game.download.modpack.platform.modrinth.ModrinthManifest
import com.movtery.zalithlauncher.game.download.modpack.platform.modrinth.ModrinthPack
import com.movtery.zalithlauncher.utils.file.locateRealRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * A profile exported from Haven Client on a PC ("<name>.nova.zip"): nova-instance.json (name, game version, loader)
 * next to mods/, config/, resourcepacks/, shaderpacks/, options.txt and maybe saves/. It is read as a Modrinth pack
 * with no downloads whose overrides are those folders.
 */
object HavenProfilePackParser : PackParser {
    override suspend fun parse(packFolder: File): AbstractPack? = withContext(Dispatchers.IO) {
        val root = locateRealRoot(packFolder)
        val meta = File(root, "nova-instance.json").takeIf { it.isFile } ?: return@withContext null
        val o = JSONObject(meta.readText())
        val mc = o.optString("version").takeIf { it.isNotBlank() } ?: return@withContext null
        // blank: the PC picks the newest loader at launch, retrieveLoader does the same
        val lv = o.optString("loaderVersion").takeIf { it != "null" }.orEmpty()
        val deps = mutableMapOf("minecraft" to mc)
        when (o.optString("loader")) {
            "fabric" -> deps["fabric-loader"] = lv
            "quilt" -> deps["quilt-loader"] = lv
            "forge" -> deps["forge"] = lv
            "neoforge" -> deps["neoforge"] = lv
        }
        val overrides = File(root, "overrides").apply { mkdirs() }
        root.listFiles()?.forEach { f ->
            if (f != meta && f != overrides && !f.renameTo(File(overrides, f.name))) error("${f.name} taşınamadı")
        }
        val name = o.optString("name").takeIf { it.isNotBlank() } ?: "Haven $mc"
        ModrinthPack(root, ModrinthManifest("minecraft", 1, name, name, "Haven Client profili", emptyArray(), deps))
    }

    override fun getIdentifier(): String = "HavenProfile"
}
