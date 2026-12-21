package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object PhotoStorage {
    private const val MAX_PHOTO_DIMENSION_PX = 1024
    private const val JPEG_QUALITY = 85

    suspend fun saveRoutinePhoto(
        context: Context,
        routineId: Long,
        sourceUri: Uri,
        clock: MonoliteClock = SystemMonoliteClock
    ): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(sourceUri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                }

                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@runCatching null
                }

                val sampleSize = computeInSampleSize(
                    width = bounds.outWidth,
                    height = bounds.outHeight,
                    maxDimension = MAX_PHOTO_DIMENSION_PX
                )

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                var decoded: Bitmap? = null
                var finalBitmap: Bitmap? = null
                try {
                    val loaded = resolver.openInputStream(sourceUri)?.use { input ->
                        BitmapFactory.decodeStream(input, null, decodeOpts)
                    } ?: return@runCatching null
                    decoded = loaded

                    val orientation = runCatching {
                        resolver.openInputStream(sourceUri)?.use { exifStream ->
                            ExifInterface(exifStream).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL
                            )
                        } ?: ExifInterface.ORIENTATION_NORMAL
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

                    val transformed = applyExifAndScale(loaded, orientation, MAX_PHOTO_DIMENSION_PX)
                    finalBitmap = transformed

                    val dir = File(context.filesDir, "routine_photos").apply { mkdirs() }
                    val destination = File(dir, "routine_${routineId}_${clock.nowMillis()}.jpg")
                    val writeSuccess = runCatching {
                        destination.outputStream().use { output ->
                            transformed.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
                        }
                    }.getOrDefault(false)

                    if (!writeSuccess || !destination.exists() || destination.length() <= 0L) {
                        destination.delete()
                        return@runCatching null
                    }

                    dir.listFiles()
                        ?.filter { it.name.startsWith("routine_${routineId}_") && it.absolutePath != destination.absolutePath }
                        ?.forEach { it.delete() }

                    destination.absolutePath
                } finally {
                    finalBitmap?.let { bmp ->
                        if (bmp !== decoded && !bmp.isRecycled) bmp.recycle()
                    }
                    decoded?.let { bmp ->
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
            }.getOrNull()
        }

    suspend fun deleteRoutinePhoto(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        runCatching { File(path).delete() }
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var inSampleSize = 1
        var halfW = width / 2
        var halfH = height / 2
        while (halfW / inSampleSize >= maxDimension || halfH / inSampleSize >= maxDimension) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    internal fun buildExifTransformMatrix(
        orientation: Int,
        width: Int,
        height: Int,
        maxDimension: Int
    ): Matrix {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        val maxSide = maxOf(width, height)
        if (maxSide > maxDimension && maxSide > 0) {
            val scale = maxDimension.toFloat() / maxSide.toFloat()
            matrix.postScale(scale, scale)
        }
        return matrix
    }

    private fun applyExifAndScale(
        bitmap: Bitmap,
        orientation: Int,
        maxDimension: Int
    ): Bitmap {
        val matrix = buildExifTransformMatrix(
            orientation = orientation,
            width = bitmap.width,
            height = bitmap.height,
            maxDimension = maxDimension
        )
        return if (matrix.isIdentity) {
            bitmap
        } else {
            runCatching {
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            }.getOrDefault(bitmap)
        }
    }
}
