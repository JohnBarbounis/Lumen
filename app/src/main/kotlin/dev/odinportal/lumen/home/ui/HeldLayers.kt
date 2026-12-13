package dev.odinportal.lumen.home.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Pictures stacked for a crossfade that never shows less than a whole picture: a new one ([show]) goes on top unseen and
 * fades in only once it has loaded, over the old one, which stays whole under it until it is covered ([revealed]). The
 * old way (a Crossfade fading the old art out while the new one was still loading) dipped to black on every move: Art
 * Book's list, the home's backgrounds ([BackgroundStage]).
 */
@Stable
internal class HeldLayers<T>(initial: T) {
    inner class Layer(val key: T, shown: Boolean) {
        val alpha = Animatable(if (shown) 1f else 0f)
        var ready by mutableStateOf(shown)
    }

    val layers = mutableStateListOf(Layer(initial, shown = true))

    val top: T get() = layers.last().key

    fun show(key: T) {
        if (top == key) return
        // pictures still loading (never seen) give way to the newer one: only those on screen stay under it
        val base = layers.first()
        layers.removeAll { it !== base && it.alpha.value <= 0f }
        if (top == key) return
        layers += Layer(key, shown = false)
    }

    /** [layer] has faded in whole: the ones under it go. */
    fun revealed(layer: Layer) {
        val index = layers.indexOf(layer)
        if (index > 0) layers.removeRange(0, index)
    }
}
