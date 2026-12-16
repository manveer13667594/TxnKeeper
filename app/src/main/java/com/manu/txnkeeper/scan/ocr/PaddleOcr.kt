package com.manu.txnkeeper

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.nio.FloatBuffer
import java.util.concurrent.Executors

/** What PaddleOCR read from one picture, and how long each step took (ms). */
class PaddleResult(
    /** The page as text: one row per line, pieces of a row separated by two spaces. */
    val text: String,
    /** Every piece of text with its size and place (what the normal parsers take, like Google's lines). */
    val lines: List<OcrLine>,
    /** Every word with its own box, in the pixels of [imageWidth] x [imageHeight]; [RawWord.line] is the row. */
    val words: List<RawWord>,
    val imageWidth: Int,
    val imageHeight: Int,
    val totalMs: Double,
    val detectMs: Double,
    val recogniseMs: Double,
    val pieceCount: Int,
    /** Something worth knowing about the run (for example a dictionary that does not fit the model). */
    val note: String? = null
)

/**
 * Reads text from a picture with PaddleOCR (PP-OCRv6 small, or v5: detection + recognition as ONNX models).
 * The three files are in the Play asset pack ppocr_pack/src/main/assets/ppocr/ (downloaded by PaddleModels):
 *     det.onnx   (the detection model's inference.onnx)
 *     rec.onnx   (the recognition model's inference.onnx)
 *     dict.txt   (one character per line, from the recognition model's inference.yml)
 * tools/get_paddle_models.py downloads and prepares all three. Without them [hasModels] is false and the
 * caller falls back to Google's text recognition.
 *
 * Steps follow PaddleOCR's own: detector input is the picture scaled to a multiple of 32 and normalised, the
 * detector draws a probability map of where text is, boxes are cut out of it, and each box goes through the
 * recogniser at 48 px height. Images are fed as BGR, like PaddleOCR does with OpenCV. Every piece of text keeps
 * its box (position and height), and words get their own boxes from where each character was read.
 */
object PaddleOcr {

    @Volatile var lastError: String? = null
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "paddle-ocr").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    private class Loaded(val env: OrtEnvironment, val det: OrtSession, val rec: OrtSession, val dict: List<String>)
    @Volatile private var loaded: Loaded? = null

    // PaddleOCR's own numbers
    private val detMean = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val detStd = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** True when the three model files are here (downloaded from Google Play, or in assets for development). */
    fun hasModels(context: Context): Boolean = loaded != null || PaddleModels.isReady(context)

    private fun load(context: Context): Loaded? {
        loaded?.let { return it }
        return try {
            val app = context.applicationContext
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
            val dir = PaddleModels.packDir(app)
            val det: OrtSession
            val rec: OrtSession
            val dict: List<String>
            if (dir != null) {
                // Downloaded from Google Play
                det = env.createSession(java.io.File(dir, "det.onnx").absolutePath, opts)
                rec = env.createSession(java.io.File(dir, "rec.onnx").absolutePath, opts)
                dict = java.io.File(dir, "dict.txt").readLines().filter { it.isNotEmpty() }
            } else if (PaddleModels.inAssets(app)) {
                // Development builds that still carry the files in assets/ppocr
                val assets = app.assets
                det = env.createSession(assets.open("ppocr_pack/src/main/assets/ppocr/det.onnx").use { it.readBytes() }, opts)
                rec = env.createSession(assets.open("ppocr_pack/src/main/assets/ppocr/rec.onnx").use { it.readBytes() }, opts)
                dict = assets.open("ppocr_pack/src/main/assets/ppocr/dict.txt").bufferedReader().readLines().filter { it.isNotEmpty() }
            } else {
                lastError = "PaddleOCR models are not downloaded yet"
                return null
            }
            Loaded(env, det, rec, dict).also { loaded = it; lastError = null }
        } catch (e: Throwable) {
            lastError = "PaddleOCR could not start: ${e.javaClass.simpleName} ${e.message}"
            null
        }
    }

    /** Reads a bitmap in the background and gives [onDone], on the main thread, the result (null when it can't run). */
    fun readBitmap(context: Context, bitmap: Bitmap, onDone: (PaddleResult?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val result = try {
                recognise(app, bitmap)
            } catch (e: Throwable) {
                lastError = "PaddleOCR failed: ${e.javaClass.simpleName} ${e.message}"
                null
            }
            main.post { onDone(result) }
        }
    }

    /** Reads the picture in the background and gives [onDone], on the main thread, the result (null when it can't run). */
    fun read(context: Context, uri: Uri, onDone: (PaddleResult?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val result = try {
                val bitmap = loadUprightBitmap(app, uri, 2000)
                if (bitmap == null) { lastError = "PaddleOCR: could not open the image"; null } else recognise(app, bitmap)
            } catch (e: Throwable) {
                lastError = "PaddleOCR failed: ${e.javaClass.simpleName} ${e.message}"
                null
            }
            main.post { onDone(result) }
        }
    }

    private fun recognise(context: Context, bitmap: Bitmap): PaddleResult? {
        val m = load(context) ?: return null
        val t0 = System.nanoTime()

        // 1. Where is the text?
        val (dw, dh) = PaddleCore.detSize(bitmap.width, bitmap.height)
        val small = Bitmap.createScaledBitmap(bitmap, dw, dh, true)
        val detInput = FloatArray(3 * dw * dh)
        val px = IntArray(dw * dh)
        small.getPixels(px, 0, dw, 0, 0, dw, dh)
        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16 and 0xFF) / 255f
            val g = (c shr 8 and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            // BGR order, with PaddleOCR's mean and std in that order
            detInput[i] = (b - detMean[0]) / detStd[0]
            detInput[dw * dh + i] = (g - detMean[1]) / detStd[1]
            detInput[2 * dw * dh + i] = (r - detMean[2]) / detStd[2]
        }
        val detOut: FloatArray = OnnxTensor.createTensor(m.env, FloatBuffer.wrap(detInput), longArrayOf(1, 3, dh.toLong(), dw.toLong())).use { input ->
            m.det.run(mapOf(m.det.inputNames.first() to input)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val map = (out[0].value as Array<Array<Array<FloatArray>>>)[0][0]
                FloatArray(dw * dh).also { flat -> for (y in 0 until dh) System.arraycopy(map[y], 0, flat, y * dw, dw) }
            }
        }
        val boxes = PaddleCore.boxes(detOut, dw, dh)
        val detectMs = (System.nanoTime() - t0) / 1_000_000.0

        // 2. What does each box say?
        val t1 = System.nanoTime()
        val sx = bitmap.width / dw.toFloat()
        val sy = bitmap.height / dh.toFloat()
        val pieces = ArrayList<PaddleCore.Piece>()
        var note: String? = null
        for (b in boxes) {
            val x = (b.left * sx).toInt().coerceIn(0, bitmap.width - 1)
            val y = (b.top * sy).toInt().coerceIn(0, bitmap.height - 1)
            val w = ((b.right - b.left) * sx).toInt().coerceIn(1, bitmap.width - x)
            val h = ((b.bottom - b.top) * sy).toInt().coerceIn(1, bitmap.height - y)
            val crop = Bitmap.createBitmap(bitmap, x, y, w, h)
            val rw = PaddleCore.recWidth(w, h)
            val scaled = Bitmap.createScaledBitmap(crop, rw, 48, true)
            val recInput = FloatArray(3 * 48 * rw)
            val cp = IntArray(48 * rw)
            scaled.getPixels(cp, 0, rw, 0, 0, rw, 48)
            for (i in cp.indices) {
                val c = cp[i]
                recInput[i] = ((c and 0xFF) / 255f - 0.5f) / 0.5f                       // B
                recInput[48 * rw + i] = ((c shr 8 and 0xFF) / 255f - 0.5f) / 0.5f        // G
                recInput[2 * 48 * rw + i] = ((c shr 16 and 0xFF) / 255f - 0.5f) / 0.5f   // R
            }
            val decoded = OnnxTensor.createTensor(m.env, FloatBuffer.wrap(recInput), longArrayOf(1, 3, 48, rw.toLong())).use { input ->
                m.rec.run(mapOf(m.rec.inputNames.first() to input)).use { out ->
                    @Suppress("UNCHECKED_CAST")
                    val seq = (out[0].value as Array<Array<FloatArray>>)[0]
                    val classes = seq[0].size
                    if (note == null && classes != m.dict.size + 2) {
                        note = "dictionary has ${m.dict.size} entries but the model has $classes classes (expected ${m.dict.size + 2}): text may be wrong"
                    }
                    val flat = FloatArray(seq.size * classes)
                    for (t in seq.indices) System.arraycopy(seq[t], 0, flat, t * classes, classes)
                    PaddleCore.ctcDecodeFull(flat, seq.size, classes, m.dict)
                }
            }
            if (decoded.text.isNotBlank()) {
                pieces.add(PaddleCore.Piece(PaddleCore.Box(x, y, x + w, y + h, b.score), decoded.text, decoded.confidence, decoded.charSteps, decoded.steps))
            }
        }
        val recogniseMs = (System.nanoTime() - t1) / 1_000_000.0

        val rows = PaddleCore.rows(pieces)
        val lines = rows.flatMap { row -> row.pieces.map { OcrLine(it.text, it.box.height, it.box.top, it.box.bottom, it.box.left) } }
        val words = rows.flatMapIndexed { rowIndex, row ->
            row.pieces.flatMap { piece ->
                PaddleCore.words(piece).map { RawWord(it.text, it.left, piece.box.top, it.right, piece.box.bottom, rowIndex) }
            }
        }
        return PaddleResult(
            text = rows.joinToString("\n") { it.text },
            lines = lines, words = words, imageWidth = bitmap.width, imageHeight = bitmap.height,
            totalMs = (System.nanoTime() - t0) / 1_000_000.0,
            detectMs = detectMs, recogniseMs = recogniseMs, pieceCount = pieces.size, note = note
        )
    }
}

/** The photo, upright (the EXIF turn is applied, like the text recogniser does), at most [maxSide] px on its long side. */
internal fun loadUprightBitmap(context: Context, uri: Uri, maxSide: Int): Bitmap? = try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longSide = maxOf(info.size.width, info.size.height)
        if (longSide > maxSide) {
            val f = maxSide.toFloat() / longSide
            decoder.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
        }
    }
} catch (e: Exception) {
    null
}

