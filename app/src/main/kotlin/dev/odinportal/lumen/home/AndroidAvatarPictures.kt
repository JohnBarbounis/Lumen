package dev.odinportal.lumen.home

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import dev.odinportal.lumen.home.shell.AvatarPictures
import dev.odinportal.lumen.home.shell.FramingPicture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Selene's avatars on Android: built-in pictures and added pictures kept in `files/avatars`.
 */
class AndroidAvatarPictures(private val context: Context) : AvatarPictures {
    private val keptDir = File(context.filesDir, "avatars")
    private var launcher: ActivityResultLauncher<Array<String>>? = null
    private var pending: ((String) -> Unit)? = null

    fun attach(launcher: ActivityResultLauncher<Array<String>>) {
        this.launcher = launcher
    }

    fun detach(launcher: ActivityResultLauncher<Array<String>>) {
        if (this.launcher === launcher) this.launcher = null
    }

    fun onResult(uri: Uri?) {
        val callback = pending
        pending = null
        if (uri != null) callback?.invoke(uri.toString())
    }

    override fun builtIn(): List<String> {
        val names = context.assets.list(ASSET_DIR).orEmpty().filter { it.substringAfterLast('.').lowercase() in BUILT_IN_TYPES }
        // the animated ones first (Selene's GIFs, shipped as animated WebP)
        return names.sortedWith(compareBy<String> { if (it.substringAfterLast('.').lowercase() in ANIMATED_TYPES) 0 else 1 }.thenBy { it })
            .map { "avatars/$it" }
    }

    override fun kept(): List<String> =
        keptDir.listFiles().orEmpty().filter { it.isFile }.sortedByDescending { it.lastModified() }.map { it.absolutePath }

    override fun pick(onPicked: (String) -> Unit): Boolean {
        val current = launcher ?: return false
        pending = onPicked
        return try {
            current.launch(arrayOf("image/*"))
            true
        } catch (_: ActivityNotFoundException) {
            pending = null
            false
        }
    }

    override suspend fun isGif(uri: String): Boolean = withContext(Dispatchers.IO) {
        if (!uri.startsWith("content://")) return@withContext uri.endsWith(".gif", ignoreCase = true)
        val type = context.contentResolver.getType(Uri.parse(uri))
        type == "image/gif" || (type == null && open(uri).use { head -> String(head.readNBytes(3)) == "GIF" })
    }

    // Pictures with identical content share a copy.
    override suspend fun keep(source: String): String = withContext(Dispatchers.IO) {
        keptDir.mkdirs()
        val ext = if (isGif(source)) "gif" else source.substringAfterLast('.', "jpg").lowercase().takeIf { it in BUILT_IN_TYPES } ?: "jpg"
        val tmp = File(keptDir, "keeping.tmp")
        open(source).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val target = File(keptDir, "picture-${fingerprint(tmp)}.$ext")
        if (target.exists()) tmp.delete() else if (!tmp.renameTo(target)) throw IOException("Couldn't keep the picture")
        target.absolutePath
    }

    private fun fingerprint(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    override suspend fun prepareFraming(uri: String): FramingPicture? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= FRAMING_MAX) sample *= 2
            val decoded = open(uri).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: return@withContext null
            val degrees = open(uri).use { input ->
                when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
            val upright = if (degrees == 0f) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(degrees) }, true)
            val file = File(context.cacheDir, "avatar-framing.jpg")
            file.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            FramingPicture(file.absolutePath, upright.width, upright.height)
        } catch (e: IOException) {
            LumenLog.w(TAG, "Can't read the picture", e.message)
            null
        } catch (e: SecurityException) {
            LumenLog.w(TAG, "No access to the picture", e.message)
            null
        }
    }

    override suspend fun keepFramed(picture: FramingPicture, left: Int, top: Int, size: Int): String = withContext(Dispatchers.IO) {
        val source = BitmapFactory.decodeFile(picture.path) ?: throw IOException("The picture being framed is gone. Choose it again.")
        val side = size.coerceIn(1, minOf(source.width, source.height))
        val x = left.coerceIn(0, source.width - side)
        val y = top.coerceIn(0, source.height - side)
        val square = Bitmap.createBitmap(source, x, y, side, side)
        val avatar = Bitmap.createScaledBitmap(square, AVATAR_PX, AVATAR_PX, true)
        keptDir.mkdirs()
        val target = File(keptDir, "picture-${System.currentTimeMillis()}.jpg")
        target.outputStream().use { avatar.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        target.absolutePath
    }

    override suspend fun remove(path: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(path)
        file.parentFile?.canonicalPath == keptDir.canonicalPath && file.delete()
    }

    private fun open(source: String): InputStream = when {
        source.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(source)) ?: throw IOException("The picture couldn't be opened")
        source.startsWith("file://") -> File(Uri.parse(source).path.orEmpty()).inputStream()
        else -> File(source).inputStream()
    }

    companion object {
        const val ASSET_DIR = "third_party/avatars"
        private const val TAG = "LumenAvatars"
        private const val FRAMING_MAX = 2048
        // saved avatar size, like the built-in ones in Selene
        private const val AVATAR_PX = 512
        private val BUILT_IN_TYPES = setOf("jpg", "jpeg", "png", "gif", "webp")
        private val ANIMATED_TYPES = setOf("gif", "webp")
    }
}
