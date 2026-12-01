package ai.finvo.dot.mobile.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import ai.finvo.dot.mobile.core.DotOutgoingAttachment
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.max
import kotlin.math.roundToInt

object DotImageCompressor {
    fun compressFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1440,
        quality: Int = 78
    ): DotOutgoingAttachment? {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        return compressBytes(rawBytes, maxDimension, quality)
    }

    fun compressBytes(
        rawBytes: ByteArray,
        maxDimension: Int = 1440,
        quality: Int = 78
    ): DotOutgoingAttachment? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val origW = bounds.outWidth
        val origH = bounds.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sample = 1
        while (max(origW, origH) / sample > maxDimension * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return null
        val longest = max(decoded.width, decoded.height)
        val scaled = if (longest > maxDimension) {
            val ratio = maxDimension.toFloat() / longest.toFloat()
            val targetW = max(1, (decoded.width * ratio).roundToInt())
            val targetH = max(1, (decoded.height * ratio).roundToInt())
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        val outStream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, outStream)
        val w = scaled.width
        val h = scaled.height
        scaled.recycle()

        val jpegBytes = outStream.toByteArray()
        val b64 = Base64.getEncoder().encodeToString(jpegBytes)
        return DotOutgoingAttachment(
            kind = "image",
            mimeType = "image/jpeg",
            dataBase64 = b64,
            width = w,
            height = h
        )
    }
}
