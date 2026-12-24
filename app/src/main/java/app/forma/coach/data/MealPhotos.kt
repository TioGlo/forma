package app.forma.coach.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A meal photo prepared for analysis: a JPEG small enough to upload quickly. */
class PreparedPhoto(val jpeg: ByteArray, val width: Int, val height: Int)

class MealPhotos(private val context: Context) {
    private val authority = "${context.packageName}.fileprovider"
    private val captureDir get() = File(context.cacheDir, "captures").apply { mkdirs() }
    private val mealDir get() = File(context.filesDir, "meals").apply { mkdirs() }

    /** A fresh content Uri the camera app can write a full-size capture into. */
    fun newCaptureUri(): Uri {
        captureDir.listFiles()?.forEach { it.delete() }
        return FileProvider.getUriForFile(context, authority, File(captureDir, "capture-${UUID.randomUUID()}.jpg"))
    }

    /**
     * Decodes [uri], applies the EXIF rotation and scales the long edge down to [MAX_EDGE] px,
     * which is as much detail as the vision model uses and keeps uploads around a few hundred KB.
     */
    suspend fun prepare(uri: Uri): PreparedPhoto? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null

            val rotation = resolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            val scale = MAX_EDGE.toFloat() / maxOf(decoded.width, decoded.height)
            val matrix = Matrix().apply {
                if (scale < 1f) postScale(scale, scale)
                if (rotation != 0f) postRotate(rotation)
            }
            val bitmap = if (matrix.isIdentity) decoded
            else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)

            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            PreparedPhoto(out.toByteArray(), bitmap.width, bitmap.height).also {
                if (bitmap !== decoded) decoded.recycle()
                bitmap.recycle()
            }
        }.onFailure { Log.w(TAG, "Couldn't prepare the photo at $uri", it) }
            .onSuccess { if (it == null) Log.w(TAG, "The photo at $uri has no readable image in it") }
            .getOrNull()
    }

    /** Keeps the photo with the logged meal. Returns its absolute path. */
    suspend fun persist(photo: PreparedPhoto): String = withContext(Dispatchers.IO) {
        val file = File(mealDir, "meal-${UUID.randomUUID()}.jpg")
        file.writeBytes(photo.jpeg)
        file.absolutePath
    }

    private companion object {
        const val TAG = "FormaPhotos"
        const val MAX_EDGE = 1568
    }
}
