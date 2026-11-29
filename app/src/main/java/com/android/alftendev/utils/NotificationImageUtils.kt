package com.android.alftendev.utils

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.service.notification.StatusBarNotification
import androidx.collection.LruCache
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Extracts images attached to notifications (e.g., BigPictureStyle or MessagingStyle)
 * and persists compressed thumbnails in internal app storage.
 */
object NotificationImageUtils {
    private const val IMAGES_DIR = "notification_images"
    private const val MAX_IMAGE_DIM_PX = 1080
    private const val JPEG_QUALITY = 82
    private const val MAX_MEMORY_CACHE_BYTES = 8 * 1024 * 1024 // 8 MB
    private val LOGGER = CustomLog("noti-image-utils")

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }
    }

    fun getCachedBitmap(path: String?, reqWidth: Int = 720): Bitmap? {
        if (path.isNullOrBlank()) return null
        val cached = memoryCache["$path#$reqWidth"] ?: return null
        return if (!cached.isRecycled) cached else null
    }

    fun extractAndSaveNotificationImage(context: Context, sbn: StatusBarNotification): String? {
        return try {
            val extras = sbn.notification?.extras ?: return null
            val bitmap = extractBitmapFromExtras(context, extras) ?: return null
            saveBitmapToInternalStorage(context, bitmap)
        } catch (e: Exception) {
            LOGGER.log("Failed to extract notification image: ${e.message}")
            null
        }
    }

    private fun extractBitmapFromExtras(context: Context, extras: Bundle): Bitmap? {
        @Suppress("DEPRECATION")
        val picture = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)
        } else {
            extras.getParcelable(Notification.EXTRA_PICTURE)
        }
        if (picture != null && !picture.isRecycled) {
            return picture
        }

        // Check MessagingStyle messages for image attachments
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            } else {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }

            messages?.forEach { msgObj ->
                val msgBundle = msgObj as? Bundle ?: return@forEach
                val mimeType = msgBundle.getString("type")
                @Suppress("DEPRECATION")
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    msgBundle.getParcelable("uri", Uri::class.java)
                } else {
                    msgBundle.getParcelable("uri")
                }

                if (uri != null && mimeType?.startsWith("image/") == true) {
                    loadBitmapFromUri(context, uri)?.let { return it }
                }
            }
        }

        return null
    }

    private fun loadBitmapFromUri(context: Context, uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val maxDim = maxOf(info.size.width, info.size.height)
                    if (maxDim > MAX_IMAGE_DIM_PX) {
                        val scale = MAX_IMAGE_DIM_PX.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            }
        } catch (e: Exception) {
            LOGGER.log("Cannot decode image URI $uri: ${e.message}")
            null
        }
    }

    private fun saveBitmapToInternalStorage(context: Context, source: Bitmap): String? {
        val dir = File(context.filesDir, IMAGES_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            return null
        }

        val scaled = downscaleIfNeeded(source)
        val outFile = File(dir, "noti_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")

        return try {
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
            }
            outFile.absolutePath
        } catch (e: Exception) {
            LOGGER.log("Error saving notification image: ${e.message}")
            outFile.delete()
            null
        } finally {
            if (scaled !== source && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun downscaleIfNeeded(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val maxDim = maxOf(width, height)
        if (maxDim <= MAX_IMAGE_DIM_PX || width <= 0 || height <= 0) {
            return bitmap
        }
        val ratio = MAX_IMAGE_DIM_PX.toFloat() / maxDim.toFloat()
        val targetW = (width * ratio).toInt().coerceAtLeast(1)
        val targetH = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    fun loadBitmapFromPath(path: String?, reqWidth: Int = 720): Bitmap? {
        if (path.isNullOrBlank()) return null
        val cacheKey = "$path#$reqWidth"
        memoryCache[cacheKey]?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val file = File(path)
        if (!file.exists()) return null

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > reqWidth * 2) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
            memoryCache.put(cacheKey, decoded)
            decoded
        } catch (e: Exception) {
            LOGGER.log("Failed decoding image at $path: ${e.message}")
            null
        }
    }

    fun deleteNotificationImage(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            File(path).takeIf { it.exists() }?.delete()
        } catch (_: Exception) {
        }
    }

    fun clearAllNotificationImages(context: Context) {
        try {
            memoryCache.evictAll()
            File(context.filesDir, IMAGES_DIR).deleteRecursively()
        } catch (_: Exception) {
        }
    }
}
