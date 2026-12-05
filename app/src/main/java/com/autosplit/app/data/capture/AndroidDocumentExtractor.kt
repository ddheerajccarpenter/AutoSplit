package com.autosplit.app.data.capture

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface PdfExtractResult {
    data class Success(val text: String) : PdfExtractResult
    data object PasswordRequired : PdfExtractResult
    data class Error(val message: String) : PdfExtractResult
}

object AndroidDocumentExtractor {

    suspend fun extractTextFromImageUri(context: Context, uri: Uri): Result<String> {
        return runCatching {
            val image = withContext(Dispatchers.IO) {
                InputImage.fromFilePath(context, uri)
            }
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) cont.resume(result.text)
                    }
                    .addOnFailureListener { exc ->
                        if (cont.isActive) cont.resumeWithException(exc)
                    }
            }
        }
    }

    /**
     * Decrypts and extracts text from a PDF (including password-protected bank/card statements).
     * Password is used strictly in memory and never logged or persisted.
     */
    suspend fun extractTextFromPdfUri(
        context: Context,
        uri: Uri,
        password: String? = null
    ): PdfExtractResult = withContext(Dispatchers.IO) {
        try {
            PDFBoxResourceLoader.init(context.applicationContext)
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext PdfExtractResult.Error("Unable to open PDF file.")
            stream.use { input ->
                val document = if (password.isNullOrEmpty()) {
                    PDDocument.load(input)
                } else {
                    PDDocument.load(input, password)
                }
                document.use { doc ->
                    val stripper = PDFTextStripper()
                    PdfExtractResult.Success(stripper.getText(doc))
                }
            }
        } catch (_: InvalidPasswordException) {
            PdfExtractResult.PasswordRequired
        } catch (e: Exception) {
            PdfExtractResult.Error(e.message ?: "Unable to read PDF document.")
        }
    }

    suspend fun readPlainTextUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Unable to read selected file.")
        }
    }
}
