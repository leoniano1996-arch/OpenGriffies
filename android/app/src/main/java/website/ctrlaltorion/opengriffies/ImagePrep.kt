package website.ctrlaltorion.opengriffies

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Photos from the gallery can be huge or HEIC. Both networks take JPEG. */
object ImagePrep {
    private fun readUri(context: Context, uri: Uri): ByteArray {
        return try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } ?: throw ApiError(400, "That photo couldn't be read.")
    }

    private fun decodeBytes(data: ByteArray): Bitmap {
        if (data.isEmpty()) throw ApiError(400, "That photo couldn't be read.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ApiError(400, "That photo couldn't be read.")
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / (sample * 2) >= 4096) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
        }
        var bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options)
            ?: throw ApiError(400, "That photo couldn't be read.")
        // Camera photos carry an orientation tag. Turn them upright before sending.
        val degrees = try {
            when (ExifInterface(ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) {
            0f
        }
        if (degrees != 0f) {
            val matrix = Matrix().apply { postRotate(degrees) }
            val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (turned !== bitmap) bitmap = turned
        }
        return bitmap
    }

    /** A JPEG no larger than `maxSide` on its long edge. */
    fun jpeg(data: ByteArray, maxSide: Int = 2048, quality: Int = 85): ByteArray {
        val source = decodeBytes(data)
        val longest = maxOf(source.width, source.height)
        val scaled = if (longest > maxSide) {
            val scale = maxSide.toFloat() / longest
            Bitmap.createScaledBitmap(source, Math.round(source.width * scale), Math.round(source.height * scale), true)
        } else {
            source
        }
        val out = ByteArrayOutputStream()
        val flat = opaque(scaled)
        val compressed = flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
        flat.recycle()
        if (!compressed) {
            throw ApiError(400, "That photo couldn't be prepared.")
        }
        return out.toByteArray()
    }

    fun isJpeg(data: ByteArray): Boolean =
        data.size >= 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte()

    /** Sniffies uploads are announced as image/jpeg; make sure the bytes really are JPEG. */
    fun ensureJpeg(data: ByteArray): ByteArray = if (isJpeg(data)) data else jpeg(data)

    /**
     * Grindr's official Android client sends chat photos of at most 1024 px
     * (ReGrind photo/encode.rs). Keep uploads within that size and under 1 MB.
     */
    fun grindrChatJpeg(data: ByteArray): ByteArray {
        if (!isJpeg(data)) return jpeg(data, maxSide = 1024, quality = 85).let {
            if (it.size <= 1024 * 1024) it else grindrChatJpeg(it)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ApiError(400, "That photo couldn't be read.")
        if (maxOf(bounds.outWidth, bounds.outHeight) <= 1024 && data.size <= 1024 * 1024) return data
        var out = data
        for (quality in listOf(85, 75, 65)) {
            out = jpeg(data, maxSide = 1024, quality = quality)
            if (out.size <= 1024 * 1024) break
        }
        return out
    }

    /** Draw onto white so transparent PNG/WebP areas don't turn black and HDR gain maps are dropped. */
    private fun opaque(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(
            source.width, source.height, Bitmap.Config.ARGB_8888, false,
        )
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(source, 0f, 0f, null)
        return out
    }

    /** Centre-cropped square thumbnail (Sniffies wants 120×120 beside each profile photo). */
    fun thumbnail(data: ByteArray, side: Int = 120): ByteArray {
        val source = decodeBytes(data)
        val crop = minOf(source.width, source.height)
        val scale = side.toFloat() / crop
        val matrix = Matrix().apply { postScale(scale, scale) }
        val scaled = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        val x = maxOf(0, (scaled.width - side) / 2)
        val y = maxOf(0, (scaled.height - side) / 2)
        val square = Bitmap.createBitmap(scaled, x, y, minOf(side, scaled.width), minOf(side, scaled.height))
        val out = ByteArrayOutputStream()
        if (!square.compress(Bitmap.CompressFormat.JPEG, 75, out)) {
            throw ApiError(400, "That photo couldn't be prepared.")
        }
        return out.toByteArray()
    }

    fun jpeg(context: Context, uri: Uri, maxSide: Int = 2048, quality: Int = 85): ByteArray =
        jpeg(readUri(context, uri), maxSide, quality)

    /** Raw bytes for a picked photo, so the photo editor can read it once. */
    fun read(context: Context, uri: Uri): ByteArray = readUri(context, uri)

    enum class EditStep { Flip, Rotate }

    /** The crop window as fractions of the photo frame (0..1). */
    data class CropBox(val x: Float, val y: Float, val w: Float, val h: Float) {
        val untouched: Boolean get() = x < 0.005f && y < 0.005f && w > 0.995f && h > 0.995f
    }

    /** The photo upright and scaled down for the editor, at most [maxEdge] on its long edge. */
    fun preview(data: ByteArray, maxEdge: Int = 1024): Bitmap {
        val source = decodeBytes(data)
        val longest = maxOf(source.width, source.height)
        if (longest <= maxEdge) return source
        val scale = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            source,
            maxOf(1, Math.round(source.width * scale)),
            maxOf(1, Math.round(source.height * scale)),
            true,
        )
    }

    /** Flip or rotate the bitmap as asked, in order. */
    fun applySteps(source: Bitmap, steps: List<EditStep>): Bitmap {
        var bitmap = source
        for (step in steps) {
            val matrix = Matrix()
            if (step == EditStep.Flip) matrix.postScale(-1f, 1f) else matrix.postRotate(90f)
            val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (turned !== bitmap) bitmap = turned
        }
        return bitmap
    }

    /**
     * The edited photo: steps first, then the [crop] box, at most [maxEdge]
     * on its long edge.
     */
    fun edit(data: ByteArray, steps: List<EditStep>, crop: CropBox, maxEdge: Int = 1024, quality: Int = 92): ByteArray {
        val edited = applySteps(decodeBytes(data), steps)
        val x = (crop.x.coerceIn(0f, 1f) * edited.width).toInt()
        val y = (crop.y.coerceIn(0f, 1f) * edited.height).toInt()
        val w = (crop.w.coerceIn(0f, 1f) * edited.width).toInt().coerceAtLeast(1)
        val h = (crop.h.coerceIn(0f, 1f) * edited.height).toInt().coerceAtLeast(1)
        val cw = minOf(w, edited.width - x)
        val ch = minOf(h, edited.height - y)
        val cropped = Bitmap.createBitmap(edited, x.coerceIn(0, edited.width - cw), y.coerceIn(0, edited.height - ch), cw, ch)
        val longest = maxOf(cropped.width, cropped.height)
        val scaled = if (longest > maxEdge) {
            val s = maxEdge.toFloat() / longest
            Bitmap.createScaledBitmap(cropped, maxOf(1, Math.round(cropped.width * s)), maxOf(1, Math.round(cropped.height * s)), true)
        } else {
            cropped
        }
        val out = ByteArrayOutputStream()
        val flat = opaque(scaled)
        val compressed = flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
        flat.recycle()
        if (!compressed) {
            throw ApiError(400, "That photo couldn't be prepared.")
        }
        return out.toByteArray()
    }

    fun thumbnail(context: Context, uri: Uri, side: Int = 120): ByteArray =
        thumbnail(readUri(context, uri), side)
}
