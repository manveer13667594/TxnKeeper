package com.manu.txnkeeper

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Keeps the model packs for the on-device reader (see SmartExtractor).
 *
 * A pack is a folder with the two files the engine needs, one folder per region:
 *     <app files>/packs/india/model_quantized.onnx + tokenizer.json
 *     <app files>/packs/europe/...   (later, downloaded)
 *
 * The India pack ships inside the app (assets/packs/india/) and is copied out on first launch, and again
 * after an app update that carries a newer pack. Other regions are installed with [installFromZip], which a
 * future WorkManager download can call as soon as pack_europe.zip has arrived. The active region is
 * remembered, so Settings only has to call [setActiveRegion].
 */
class TransactionPackManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val packsRoot = File(appContext.filesDir, "packs")

    /** The region whose pack is used for reading. Falls back to the bundled one if the saved one is gone. */
    val activeRegion: String
        get() {
            val saved = prefs.getString(KEY_ACTIVE, null)
            return if (saved != null && isInstalled(saved)) saved else BUNDLED_REGION
        }

    /** Folder to hand to the engine as `packDir`. */
    fun activeDir(): File = dirOf(activeRegion)

    fun dirOf(region: String): File = File(packsRoot, safeName(region))

    fun isInstalled(region: String): Boolean {
        val dir = dirOf(region)
        return REQUIRED_FILES.all { File(dir, it).let { f -> f.isFile && f.length() > 0 } }
    }

    /** Regions that are ready to use, the bundled one first. */
    fun installedRegions(): List<String> {
        val found = packsRoot.listFiles { f -> f.isDirectory }?.map { it.name }?.filter { isInstalled(it) }.orEmpty()
        return found.sortedWith(compareBy({ it != BUNDLED_REGION }, { it }))
    }

    fun setActiveRegion(region: String): Boolean {
        if (!isInstalled(region)) return false
        prefs.edit().putString(KEY_ACTIVE, safeName(region)).apply()
        return true
    }

    /**
     * Copies the pack that ships inside the app into app storage, unless an up-to-date copy is there.
     * Safe to call on every launch (does nothing most of the time). Run it off the main thread.
     * Returns false when the app carries no pack or the copy failed; the rules still work then.
     */
    fun ensureBundledPack(): Boolean {
        val stamp = appVersionStamp()
        if (isInstalled(BUNDLED_REGION) && prefs.getString(KEY_BUNDLED_STAMP, null) == stamp) return true
        val assetDir = "$ASSET_ROOT/$BUNDLED_REGION"
        val names = try { appContext.assets.list(assetDir)?.toSet().orEmpty() } catch (e: Exception) { emptySet() }
        if (!names.containsAll(REQUIRED_FILES)) return isInstalled(BUNDLED_REGION)   // not bundled: keep what is there
        val ok = replaceDir(BUNDLED_REGION) { tmp ->
            for (name in REQUIRED_FILES) {
                appContext.assets.open("$assetDir/$name").use { input -> copyTo(input, File(tmp, name)) }
            }
        }
        if (ok) prefs.edit().putString(KEY_BUNDLED_STAMP, stamp).apply()
        return ok
    }

    /**
     * Installs a downloaded pack (a zip holding the pack files, either at the top or inside one folder)
     * as `packs/<region>`. The old copy of that region stays until the new one is complete, so a broken
     * download never leaves the region unusable. Returns true when the region is ready.
     */
    fun installFromZip(region: String, zip: InputStream): Boolean = replaceDir(region) { tmp ->
        val root = tmp.canonicalPath + File.separator
        ZipInputStream(zip).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                if (entry.isDirectory) continue
                val leaf = entry.name.substringAfterLast('/')
                if (leaf !in REQUIRED_FILES) continue      // ignore anything else in the zip
                val target = File(tmp, leaf)
                if (!target.canonicalPath.startsWith(root)) continue   // never write outside the pack folder
                FileOutputStream(target).use { out -> zin.copyTo(out) }
            }
        }
    }

    /** Removes a downloaded region. The bundled one can't be removed. */
    fun remove(region: String): Boolean {
        if (safeName(region) == BUNDLED_REGION) return false
        if (prefs.getString(KEY_ACTIVE, null) == safeName(region)) prefs.edit().remove(KEY_ACTIVE).apply()
        return dirOf(region).deleteRecursively()
    }

    // ------------------------------------------------------------------ helpers

    /** Fills a fresh folder with [fill], checks it holds both files, then swaps it in for the old one. */
    private fun replaceDir(region: String, fill: (File) -> Unit): Boolean {
        val name = safeName(region)
        val tmp = File(packsRoot, "$name.tmp")
        val target = File(packsRoot, name)
        return try {
            tmp.deleteRecursively()
            if (!tmp.mkdirs()) return false
            fill(tmp)
            if (!REQUIRED_FILES.all { File(tmp, it).let { f -> f.isFile && f.length() > 0 } }) {
                tmp.deleteRecursively()
                return false
            }
            target.deleteRecursively()
            tmp.renameTo(target)
        } catch (e: Exception) {
            tmp.deleteRecursively()
            false
        }
    }

    private fun copyTo(input: InputStream, to: File) {
        FileOutputStream(to).use { out -> input.copyTo(out) }
    }

    private fun safeName(region: String): String = region.lowercase().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { BUNDLED_REGION }

    /** Changes with every app update, so a newer bundled pack replaces the old copy. */
    private fun appVersionStamp(): String = try {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        "${info.longVersionCode}"
    } catch (e: Exception) {
        "0"
    }

    companion object {
        const val BUNDLED_REGION = "india"
        const val ASSET_ROOT = "packs"
        val REQUIRED_FILES = listOf("model_quantized.onnx", "tokenizer.json")
        private const val PREFS = "tx_pack_manager"
        private const val KEY_ACTIVE = "active_region"
        private const val KEY_BUNDLED_STAMP = "bundled_stamp"
    }
}
