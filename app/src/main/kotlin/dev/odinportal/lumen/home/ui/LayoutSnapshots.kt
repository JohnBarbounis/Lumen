package dev.odinportal.lumen.home.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.home.shell.HomeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/*
 * Settings > Layout's previews from Lumen itself (user, 2026-12-07: "an actual screenshot from ours"): each home layout,
 * once it has been on screen a few seconds, is kept as a small picture in Lumen's own files (never shared), and the
 * Layout list shows it. A layout not used yet shows its sketch.
 */

/** True inside a layout drawn out of sight for its preview: it sets nothing on the shell. */
val LocalSnapshotRender = androidx.compose.runtime.staticCompositionLocalOf { false }

object LayoutSnapshots {
    private const val DIR = "layout_previews"

    /** The screenshot taken on screen; [drawnFile] the one drawn out of sight for a layout not opened yet. */
    fun file(context: Context, mode: HomeMode): File = File(File(context.filesDir, DIR), "${mode.storageId}.jpg")
    private fun drawnFile(context: Context, mode: HomeMode): File = File(File(context.filesDir, DIR), "${mode.storageId}-drawn.jpg")

    /** Bumped when a picture is saved, so an open preview reads it again. */
    var version by mutableStateOf(0)
        private set

    internal suspend fun save(context: Context, mode: HomeMode, picture: Bitmap, drawn: Boolean = false) = withContext(Dispatchers.IO) {
        runCatching {
            // the screen's own size (user 2026-12-07: "make it hd"), as a good JPEG
            val target = if (drawn) drawnFile(context, mode) else file(context, mode)
            target.parentFile?.mkdirs()
            File(target.parentFile, "${mode.storageId}.png").delete()
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, SNAPSHOT_QUALITY, it) }
            temp.renameTo(target)
            android.util.Log.e("LumenLayouts", "Kept the ${mode.label} preview")
        }.onFailure { LumenLog.e("LumenLayouts", "Couldn't keep the layout preview", it.message) }
        withContext(Dispatchers.Main) { version++ }
    }

    /** A picture of any kind (a layout drawn out of sight needs none drawn again). */
    fun has(context: Context, mode: HomeMode): Boolean = file(context, mode).exists() || drawnFile(context, mode).exists()

    /** A screenshot taken on screen: kept until the player asks for a new one ([forget]). */
    fun hasScreenshot(context: Context, mode: HomeMode): Boolean = file(context, mode).exists()

    /** Settings > Layout's Retake: [mode]'s pictures go; the next time it is on screen it is taken again (user 2026-12-07). */
    suspend fun forget(context: Context, mode: HomeMode) {
        withContext(Dispatchers.IO) {
            file(context, mode).delete()
            drawnFile(context, mode).delete()
        }
        version++
    }

    /** [mode]'s kept picture, or null when it hasn't been on screen yet. */
    @Composable
    fun rememberPicture(mode: HomeMode): ImageBitmap? {
        val context = LocalContext.current
        val picture by produceState<ImageBitmap?>(null, mode, version) {
            value = withContext(Dispatchers.IO) {
                // (the first, small PNG pictures were blurry full screen: gone, the layout shows its sketch until it is taken again)
                File(file(context, mode).parentFile, "${mode.storageId}.png").delete()
                (file(context, mode).takeIf { it.exists() } ?: drawnFile(context, mode).takeIf { it.exists() })
                    ?.let { runCatching { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }.getOrNull() }
            }
        }
        return picture
    }
}

/**
 * Keeps a screenshot of the screen for this layout ([mode]) once it has shown for [SNAPSHOT_AFTER_MILLIS] while [shown]
 * says it is the whole home on screen: Android's own copy of the window (PixelCopy), so it is exactly what was on
 * screen, the top bar and the button guide too. Once each time the layout is shown.
 */
@Composable
fun Modifier.layoutSnapshot(mode: HomeMode, inFront: () -> Boolean, still: () -> Boolean, showGuide: () -> Unit): Modifier {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val front = androidx.compose.runtime.rememberUpdatedState(inFront)
    val quiet = androidx.compose.runtime.rememberUpdatedState(still)
    val guideUp = androidx.compose.runtime.rememberUpdatedState(showGuide)
    // the button guide in the picture (user 2026-12-07): it hides a moment after the last input, so once the home is in
    // front and still, the guide is brought up and the picture taken as it settles
    val guide = androidx.compose.runtime.rememberUpdatedState(LocalChrome.current.idle.hintsVisible)
    // taken again each time the layout comes back in front (the home stays composed under other screens)
    val frontNow = inFront()
    LaunchedEffect(mode, frontNow, LayoutSnapshots.version) {
        if (!frontNow) return@LaunchedEffect
        // a screenshot is taken once and kept (the game on it is the player's choice: Retake in Settings > Layout clears it)
        if (withContext(Dispatchers.IO) { LayoutSnapshots.hasScreenshot(context, mode) }) return@LaunchedEffect
        delay(SNAPSHOT_AFTER_MILLIS)
        while (!(front.value() && quiet.value())) delay(SNAPSHOT_POLL_MILLIS)
        if (!guide.value) {
            guideUp.value()
            delay(GUIDE_FADE_MILLIS)
        }
        if (!front.value()) return@LaunchedEffect
        val window = (view.context as? android.app.Activity ?: context as? android.app.Activity)?.window
        if (window == null || view.width <= 0 || view.height <= 0) {
            LumenLog.e("LumenLayouts", "No window to copy for the layout preview")
            return@LaunchedEffect
        }
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val result = kotlinx.coroutines.suspendCancellableCoroutine<Int> { done ->
            runCatching {
                android.view.PixelCopy.request(window, picture, { code -> done.resume(code) { } }, android.os.Handler(android.os.Looper.getMainLooper()))
            }.onFailure { done.resume(-1) { } }
        }
        if (result == android.view.PixelCopy.SUCCESS) {
            LayoutSnapshots.save(context, mode, picture)
        } else {
            LumenLog.e("LumenLayouts", "Couldn't copy the screen for the layout preview", result)
        }
        picture.recycle()
    }
    return this
}

private const val SNAPSHOT_AFTER_MILLIS = 2_000L
private const val SNAPSHOT_POLL_MILLIS = 300L
private const val GUIDE_FADE_MILLIS = 600L
private const val SNAPSHOT_QUALITY = 92


/**
 * A layout drawn out of sight (Settings > Layout's preview of one never opened, user 2026-12-07: "what if its a new
 * install?"): recorded into a layer that is never put on screen, kept as its picture once its art has had [settleMillis]
 * to load, then [done] runs. The real screen's own picture replaces it the first time the layout is used.
 */
@Composable
fun OffstageSnapshot(mode: HomeMode, settleMillis: Long, done: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val layer = rememberGraphicsLayer()
    val finished = androidx.compose.runtime.rememberUpdatedState(done)
    LaunchedEffect(mode) {
        android.util.Log.e("LumenLayouts", "Drawing the ${mode.label} preview out of sight")
        delay(settleMillis)
        val picture = runCatching { layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false) }
            .onFailure { LumenLog.e("LumenLayouts", "Couldn't draw the ${mode.label} preview", it.message) }
            .getOrNull()
        if (picture != null) {
            // under the layout, the backdrop it would have over it (the shell's own isn't in the layer)
            val full = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(full).apply {
                drawColor(android.graphics.Color.BLACK)
                drawBitmap(picture, 0f, 0f, null)
            }
            LayoutSnapshots.save(context, mode, full, drawn = true)
            full.recycle()
            picture.recycle()
        }
        finished.value()
    }
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxSize()
            .drawWithContent { layer.record { this@drawWithContent.drawContent() } },
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSnapshotRender provides true) { content() }
    }
}
