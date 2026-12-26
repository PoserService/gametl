package local.gametl

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions

class TextBlockInfo(val text: String, val box: Rect)

/** Reads Japanese text from a screenshot, on the device. Callbacks run on the main thread. */
object Ocr {
    private val recognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    fun recognize(bitmap: Bitmap, onDone: (List<TextBlockInfo>) -> Unit, onError: (String) -> Unit) {
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val blocks = ArrayList<TextBlockInfo>()
                for (block in result.textBlocks) {
                    val box = block.boundingBox
                    val text = block.text.trim()
                    if (box != null && text.isNotEmpty()) blocks.add(TextBlockInfo(text, box))
                }
                onDone(blocks)
            }
            .addOnFailureListener { error ->
                onError(error.message ?: error.javaClass.simpleName)
            }
    }
}
