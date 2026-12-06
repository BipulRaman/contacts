package `in`.bipul.contacts.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.min

/**
 * Contact photos: one square JPEG per contact in the app's private files (photos/<uid>.jpg), so
 * they're as private as the contacts and go into the same backups.
 */
class Photos(private val dir: File) {

    fun file(uid: String) = File(dir, "$uid.jpg")

    fun read(uid: String): ByteArray? = file(uid).takeIf { it.isFile }?.readBytes()

    /** Saves an already [prepare]d JPEG, replacing any photo [uid] had. */
    fun write(uid: String, jpeg: ByteArray) {
        dir.mkdirs()
        val temp = File(dir, "$uid.tmp")
        temp.writeBytes(jpeg)
        if (!temp.renameTo(file(uid))) {
            file(uid).writeBytes(jpeg)
            temp.delete()
        }
    }

    fun delete(uid: String) {
        file(uid).delete()
    }

    fun copy(fromUid: String, toUid: String): Boolean {
        val bytes = read(fromUid) ?: return false
        write(toUid, bytes)
        return true
    }

    /** The photo decoded at about [sizePx] (never smaller), or null without one. */
    fun bitmap(uid: String, sizePx: Int): Bitmap? {
        val f = file(uid)
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        /** Side of a stored photo: sharp on the contact page, small enough for Android's 25 MB backup quota. */
        const val SIZE = 512

        /**
         * Any picked or imported image as a stored contact photo: turned upright (EXIF), centre-cropped
         * to a square, at most [SIZE] px, on white (for transparent PNGs), as JPEG. Null if it isn't an image.
         */
        fun prepare(bytes: ByteArray): ByteArray? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIZE) sample *= 2
            val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            val side = min(source.width, source.height)
            val out = min(side, SIZE).coerceAtLeast(1)
            val matrix = Matrix().apply {
                postTranslate(-(source.width - side) / 2f, -(source.height - side) / 2f)
                postRotate(rotation(bytes).toFloat(), side / 2f, side / 2f)
                postScale(out.toFloat() / side, out.toFloat() / side)
            }
            val square = createBitmap(out, out)
            Canvas(square).apply {
                drawColor(Color.WHITE)
                drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            return ByteArrayOutputStream().use {
                square.compress(Bitmap.CompressFormat.JPEG, 85, it)
                it.toByteArray()
            }
        }

        private fun rotation(bytes: ByteArray): Int = try {
            when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: IOException) {
            0
        } catch (e: RuntimeException) {
            0
        }
    }
}
