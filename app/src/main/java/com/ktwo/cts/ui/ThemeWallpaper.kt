package com.ktwo.cts.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.ktwo.cts.data.Prefs
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Photo picker grants read access; keep only a bounded, private copy on successful import. */
internal suspend fun importThemeWallpaper(context: Context, uri: Uri): Unit = withContext(Dispatchers.IO) {
    val directory = File(context.filesDir, "theme-wallpapers")
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create theme image directory")
    val target = File(directory, "wallpaper-${UUID.randomUUID()}.jpg")
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        val largest = maxOf(width, height)
        if (minOf(width, height) <= 0 || largest > 65_535) throw IOException("Invalid image dimensions")
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSize(
            minOf(width, maxOf(1, (width.toLong() * 1920 / largest).toInt())),
            minOf(height, maxOf(1, (height.toLong() * 1920 / largest).toInt())),
        )
    }
    try {
        target.outputStream().use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw IOException("Cannot encode theme image")
            out.fd.sync()
        }
        // The pointer is published after the whole file; don't undo it from a cancelled caller.
        Prefs.setWallpaperUri(context, target.absolutePath)
        directory.listFiles()?.filter { it != target && it.name.matches(ownedWallpaperName) }
            ?.forEach { runCatching { it.delete() } }
    } finally {
        bitmap.recycle()
    }
}

private val ownedWallpaperName = Regex("wallpaper-[a-f0-9-]{36}\\.jpg")

@Composable
internal fun rememberThemeWallpaper(path: String, maxDimension: Int): ImageBitmap? = key(path, maxDimension) {
    val context = LocalContext.current.applicationContext
    val loaded by produceState<ImageBitmap?>(null, path, maxDimension) {
        value = withContext(Dispatchers.IO) { decodeThemeWallpaper(context, path, maxDimension)?.asImageBitmap() }
    }
    loaded
}

/** The caller owns the resulting bitmap. Invalid/missing photos select the existing theme backdrop. */
internal fun decodeThemeWallpaper(context: Context, path: String, maxDimension: Int): Bitmap? {
    if (path.isBlank() || maxDimension <= 0) return null
    val file = File(path)
    return try {
        fun decode(options: BitmapFactory.Options): Bitmap? {
            val stream = if (file.isAbsolute) file.inputStream()
                         else context.contentResolver.openInputStream(Uri.parse(path))
            return stream?.use { BitmapFactory.decodeStream(it, null, options) }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        if (minOf(bounds.outWidth, bounds.outHeight) <= 0 || largest > 65_535) return null
        var sample = 1
        while ((largest + sample - 1) / sample > maxDimension) sample *= 2
        decode(BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false })
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
