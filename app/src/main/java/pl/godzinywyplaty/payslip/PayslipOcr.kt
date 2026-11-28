package pl.godzinywyplaty.payslip

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class OcrError { UNREADABLE, NOT_A_PAYSLIP, NO_TEXT }

sealed interface OcrResult {
    /** Raw text as ML Kit read it; the parser turns it into fields. */
    data class Success(val text: String) : OcrResult
    data class Failure(val error: OcrError, val cause: Throwable? = null) : OcrResult
}

/**
 * On-device ML Kit text recognition for a payslip photo. The caller supplies the content Uri from
 * the system photo picker, so there is no camera permission and no CameraX here.
 *
 * `InputImage.fromFilePath` decodes the file and applies its EXIF rotation, so a sideways or
 * upside-down shot still reads. Every failure — unreadable file, closed resolver, ML Kit error —
 * comes back as [OcrResult.Failure], never as an exception.
 */
object PayslipOcr {

    suspend fun recognize(context: Context, uri: Uri): OcrResult = withContext(Dispatchers.IO) {
        val recognizer: TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val image = InputImage.fromFilePath(context, uri)
            val text = recognizer.process(image).await().text.trim()
            when {
                text.isEmpty() -> OcrResult.Failure(OcrError.NO_TEXT)
                !PayslipParser.looksLikePayslip(text) -> OcrResult.Failure(OcrError.NOT_A_PAYSLIP)
                else -> OcrResult.Success(text)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            OcrResult.Failure(OcrError.UNREADABLE, t)
        } finally {
            recognizer.close()
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { if (cont.isActive) cont.resume(it) }
        addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}
