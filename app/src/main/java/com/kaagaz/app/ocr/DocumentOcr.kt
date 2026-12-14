package com.kaagaz.app.ocr

import android.graphics.Rect
import android.os.SystemClock
import com.kaagaz.app.camera.decodeDocumentBitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

internal data class OcrResult(
    val text: String,
    val elapsedMillis: Long,
    val isPartial: Boolean,
)

internal class DocumentOcr {
    private val scanMutex = Mutex()

    suspend fun read(file: File): OcrResult = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            val started = SystemClock.elapsedRealtime()
            val bitmap = decodeDocumentBitmap(file) ?: throw IOException("Could not read captured image")
            try {
                currentCoroutineContext().ensureActive()
                val image = InputImage.fromBitmap(bitmap, 0)
                val latin = recognizePass(image) { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
                currentCoroutineContext().ensureActive()
                val devanagari = recognizePass(image) {
                    TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                }
                currentCoroutineContext().ensureActive()
                if (latin == null && devanagari == null) throw IOException("Both OCR passes failed")
                OcrResult(
                    text = mergeLines(latin, devanagari),
                    elapsedMillis = SystemClock.elapsedRealtime() - started,
                    isPartial = latin == null || devanagari == null,
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    private suspend fun recognizePass(image: InputImage, client: () -> TextRecognizer): Text? =
        try {
            client().use { recognizer ->
                // Keep the image and recognizer alive until ML Kit has finished using them.
                suspendCoroutine { continuation ->
                    recognizer.process(image).addOnCompleteListener(Executor { it.run() }) { task ->
                        if (task.isSuccessful) {
                            continuation.resume(task.result)
                        } else {
                            continuation.resumeWithException(task.exception ?: IOException("OCR pass ended early"))
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
}

private fun mergeLines(latin: Text?, devanagari: Text?): String {
    if (latin == null || latin.text.isBlank()) return devanagari?.text.orEmpty()
    if (devanagari == null || devanagari.text.isBlank()) return latin.text

    val latinLines = latin.textBlocks.flatMap { it.lines }
    val hindiLines = devanagari.textBlocks.flatMap { it.lines }.filter { line ->
        line.text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.DEVANAGARI }
    }
    if (hindiLines.isEmpty()) return latin.text

    // Prefer the Devanagari model's text where both passes saw the same printed line.
    val lines = latinLines.filterNot { latinLine ->
        hindiLines.any { hindiLine -> coversLine(hindiLine.boundingBox, latinLine.boundingBox) }
    } + hindiLines
    return lines.sortedWith(
        compareBy<Text.Line> { it.boundingBox?.top ?: Int.MAX_VALUE }
            .thenBy { it.boundingBox?.left ?: Int.MAX_VALUE },
    ).joinToString("\n") { it.text }
}

private fun coversLine(preferred: Rect?, other: Rect?): Boolean {
    if (preferred == null || other == null || other.isEmpty) return false
    val width = minOf(preferred.right, other.right) - maxOf(preferred.left, other.left)
    val height = minOf(preferred.bottom, other.bottom) - maxOf(preferred.top, other.top)
    return width >= other.width() * 0.65f && height >= minOf(preferred.height(), other.height()) * 0.7f
}
