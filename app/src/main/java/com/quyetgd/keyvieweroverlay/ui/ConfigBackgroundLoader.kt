package com.quyetgd.keyvieweroverlay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Shared loader/saver for the user's optional alignment screenshot stored in app-private storage,
 * keeping KeyViewerConfigActivity and HitboxConfigActivity synchronized without duplicating code.
 */
object ConfigBackgroundLoader {

    suspend fun importFromUri(context: Context, uri: Uri, maxEdgePx: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val dest = KeyViewerPreferences.configBackgroundFile(appCtx)
            val decoded = decodeSampledBitmapFromUri(appCtx, uri, maxEdgePx) ?: return@withContext null
            saveCompressedPreview(decoded, dest)
            decoded
        }

    suspend fun loadSaved(context: Context): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = KeyViewerPreferences.configBackgroundFile(context.applicationContext)
            if (!file.exists()) return@withContext null
            try {
                BitmapFactory.decodeFile(file.absolutePath)
            } catch (_: Exception) {
                null
            }
        }

    suspend fun deleteSaved(context: Context) {
        withContext(Dispatchers.IO) {
            val file = KeyViewerPreferences.configBackgroundFile(context.applicationContext)
            try {
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeSampledBitmapFromUri(context: Context, uri: Uri, maxEdgePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val largest = maxOf(info.size.width, info.size.height)
                if (largest > maxEdgePx && largest > 0) {
                    val scale = maxEdgePx.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
        }
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sample = 1
        while (maxDim / sample > maxEdgePx) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }

    private fun saveCompressedPreview(bitmap: Bitmap, dest: File) {
        val temp = File(dest.parentFile, "${dest.name}.tmp")
        FileOutputStream(temp).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        if (!temp.renameTo(dest)) {
            temp.copyTo(dest, overwrite = true)
            temp.delete()
        }
    }
}
