package com.manu.txnkeeper

import android.content.Context
import com.google.android.play.core.assetpacks.AssetPackManager
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.AssetPackState
import com.google.android.play.core.assetpacks.AssetPackStateUpdateListener
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Where the PaddleOCR models are: not there yet, coming down from Google Play, ready, or the download failed. */
sealed interface PaddleModelState {
    data object Missing : PaddleModelState
    data class Downloading(val percent: Int) : PaddleModelState
    data object Ready : PaddleModelState
    data class Failed(val reason: String) : PaddleModelState
}

/**
 * The PaddleOCR model files (det.onnx, rec.onnx, dict.txt) live in a Google Play asset pack ("ppocr_pack",
 * on-demand), so the app itself stays small. [ensure] asks Play to download them; until they are there
 * [isReady] is false and scanning uses Google's text recognition, so a scan never waits or fails.
 *
 * Works only for an app installed from Google Play (or from a local bundletool test install). An app
 * run straight from Android Studio has no pack; models still in assets/ppocr (kept for development) are used then.
 */
object PaddleModels {
    const val PACK = "ppocr_pack"
    // Inside a pack, and inside the app's assets once a pack is fused into it, the files sit at "ppocr/...".
    // (ppocr_pack/src/main/assets/ is the folder in the project; it is not part of the path on the phone.)
    const val DIR = "ppocr"

    private val _state = MutableStateFlow<PaddleModelState>(PaddleModelState.Missing)
    val state: StateFlow<PaddleModelState> = _state

    @Volatile private var manager: AssetPackManager? = null
    private var listening = false

    private fun manager(context: Context): AssetPackManager =
        manager ?: AssetPackManagerFactory.getInstance(context.applicationContext).also { manager = it }

    /** The folder with the three files, from the downloaded pack. Null when it has not been downloaded. */
    fun packDir(context: Context): File? = try {
        manager(context).getPackLocation(PACK)?.assetsPath()?.let { File(it, DIR) }
            ?.takeIf { hasFiles { name -> File(it, name).isFile } }
    } catch (e: Throwable) {
        null
    }

    /** True when the models are in the app's own assets (a development build that still has them there). */
    fun inAssets(context: Context): Boolean = try {
        context.applicationContext.assets.list(DIR)?.toSet().orEmpty().let { names -> hasFiles { it in names } }
    } catch (e: Throwable) {
        false
    }

    private fun hasFiles(has: (String) -> Boolean) = listOf("det.onnx", "rec.onnx", "dict.txt").all(has)

    fun isReady(context: Context): Boolean = packDir(context) != null || inAssets(context)

    /** Starts the download if the models are not here yet. Safe to call again and again. */
    fun ensure(context: Context) {
        val app = context.applicationContext
        if (isReady(app)) {
            _state.value = PaddleModelState.Ready
            return
        }
        if (_state.value is PaddleModelState.Downloading) return
        try {
            val m = manager(app)
            if (!listening) {
                listening = true
                m.registerListener(AssetPackStateUpdateListener { update -> onUpdate(app, update) })
            }
            _state.value = PaddleModelState.Downloading(0)
            m.fetch(listOf(PACK)).addOnFailureListener {
                _state.value = PaddleModelState.Failed(it.message ?: "Google Play could not start the download")
            }
        } catch (e: Throwable) {
            _state.value = PaddleModelState.Failed(e.message ?: "Download is not available")
        }
    }

    private fun onUpdate(app: Context, update: AssetPackState) {
        if (update.name() != PACK) return
        _state.value = when (update.status()) {
            AssetPackStatus.COMPLETED ->
                if (isReady(app)) PaddleModelState.Ready else PaddleModelState.Failed("The downloaded files are incomplete")
            AssetPackStatus.FAILED -> PaddleModelState.Failed("Download failed (code ${update.errorCode()})")
            AssetPackStatus.CANCELED -> PaddleModelState.Missing
            AssetPackStatus.NOT_INSTALLED -> PaddleModelState.Missing
            AssetPackStatus.WAITING_FOR_WIFI -> PaddleModelState.Downloading(0)
            else -> {
                val total = update.totalBytesToDownload()
                PaddleModelState.Downloading(if (total > 0) (update.bytesDownloaded() * 100 / total).toInt() else 0)
            }
        }
    }
}
