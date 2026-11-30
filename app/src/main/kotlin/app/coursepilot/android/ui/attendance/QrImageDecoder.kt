package app.coursepilot.android.ui.attendance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface QrImageDecodeResult {
    data class Success(val text: String) : QrImageDecodeResult
    data class Failure(val message: String) : QrImageDecodeResult
}

/**
 * Decodes a QR code from an image chosen through the system photo picker. No media permission is
 * involved: the picker grants access to the single selected [Uri].
 */
object QrImageDecoder {

    suspend fun decode(context: Context, uri: Uri): QrImageDecodeResult = withContext(Dispatchers.IO) {
        val bitmap = try {
            loadBitmap(context, uri)
        } catch (error: Exception) {
            return@withContext QrImageDecodeResult.Failure(
                "无法读取所选图片：${error.message?.takeIf { it.isNotBlank() } ?: "格式不受支持"}",
            )
        } catch (error: OutOfMemoryError) {
            return@withContext QrImageDecodeResult.Failure("所选图片过大，无法解码。请换一张较小的图片。")
        }
        try {
            val text = decodeBitmap(bitmap)
            if (text.isNullOrBlank()) {
                QrImageDecodeResult.Failure("未能在图片中识别到二维码。请选择二维码清晰、完整的图片后重试。")
            } else {
                QrImageDecodeResult.Success(text)
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Keeps the bitmap software-backed so [Bitmap.getPixels] stays available for ZXing. */
    private fun loadBitmap(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_DIMENSION) {
                var sampleSize = 1
                while (longest / (sampleSize * 2) >= MAX_DIMENSION) {
                    sampleSize *= 2
                }
                decoder.setTargetSampleSize(sampleSize)
            }
        }
    }

    private fun decodeBitmap(bitmap: Bitmap): String? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader()
        reader.setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8",
            ),
        )
        return try {
            reader.decodeWithState(binary).text
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }

    private const val MAX_DIMENSION = 2048
}
