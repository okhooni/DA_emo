package com.okhooni.daemoticon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

object StickerBitmapCache {
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = (maxMemoryKb / 8).coerceIn(4 * 1024, 24 * 1024)

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun loadInto(context: Context, item: StickerItem, imageView: ImageView) {
        val key = item.uniqueKey
        imageView.tag = key
        val cached = memoryCache.get(key)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            return
        }

        imageView.setImageDrawable(null)
        val appContext = context.applicationContext
        executor.execute {
            val bmp = decodeThumb(appContext, item)
            if (bmp != null) {
                memoryCache.put(key, bmp)
                mainHandler.post {
                    if (imageView.tag == key) {
                        imageView.setImageBitmap(bmp)
                    }
                }
            }
        }
    }

    private fun decodeThumb(context: Context, item: StickerItem): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 2 // 512px -> 256px crisp grid thumbnail
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            if (item.isRemote) {
                val f = File(item.filePath)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath, opts) else null
            } else {
                context.assets.open("stickers/${item.filePath}").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
