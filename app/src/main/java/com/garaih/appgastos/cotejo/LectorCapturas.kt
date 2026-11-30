package com.garaih.appgastos.cotejo

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Lee el texto de una captura con ML Kit en el propio móvil (modelo incluido en la app:
 * la imagen no sale del teléfono ni se guarda).
 */
object LectorCapturas {
    suspend fun leer(context: Context, uri: Uri): List<LineaOcr> {
        val imagen = InputImage.fromFilePath(context, uri)
        val reconocedor = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val texto = suspendCancellableCoroutine { cont ->
                reconocedor.process(imagen)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
            return texto.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
                val r = l.boundingBox ?: return@mapNotNull null
                LineaOcr(l.text, r.left, r.top, r.right, r.bottom)
            }
        } finally {
            reconocedor.close()
        }
    }
}
