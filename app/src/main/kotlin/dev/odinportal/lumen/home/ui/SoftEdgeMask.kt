package dev.odinportal.lumen.home.ui

import android.content.Context
import android.graphics.BitmapFactory
import dev.odinportal.lumen.home.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object SoftEdgeMask {
    @Volatile
    private var cached: ImageBitmap? = null

    fun cachedOrNull(): ImageBitmap? = cached

    suspend fun load(context: Context): ImageBitmap = withContext(Dispatchers.IO) {
        cached ?: checkNotNull(
            BitmapFactory.decodeResource(context.resources, R.drawable.soft_edge_mask, BitmapFactory.Options().apply { inSampleSize = 2 }),
        ) { "Couldn't decode the soft edge mask" }.asImageBitmap().also { cached = it }
    }
}

@Composable
fun rememberSoftEdgeMask(): ImageBitmap? {
    val context = LocalContext.current
    val mask = produceState(SoftEdgeMask.cachedOrNull(), context) { value = SoftEdgeMask.load(context) }
    return mask.value
}
