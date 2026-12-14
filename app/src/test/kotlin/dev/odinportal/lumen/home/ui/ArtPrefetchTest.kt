package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenScale
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.LumenTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ArtPrefetchTest {
    @get:Rule
    val compose = createComposeRule()

    private val games = (0 until 7).map { i ->
        GameView(fakeGame(i).copy(artwork = GameArtwork(coverUri = "/art/cover$i.jpg", heroUri = "/art/hero$i.jpg")), null)
    }

    private class FakeDisposable : Disposable {
        override val job = CompletableDeferred<ImageResult>()
        override var isDisposed = false
        override fun dispose() {
            isDisposed = true
        }
    }

    @Test
    fun theNeighboursAreTwoEachSideNearestFirst() {
        assertEquals(listOf(4, 2, 5, 1), neighbourIndices(3, 7))
        assertEquals(listOf(1, 2), neighbourIndices(0, 7))
        assertEquals(listOf(5, 4), neighbourIndices(6, 7))
        assertEquals(emptyList<Int>(), neighbourIndices(0, 1))
    }

    @Test
    fun aSettledSelectionWarmsTheNeighboursAtTheScreensSizesAndAHeldMoveWarmsNothing() {
        val sent = mutableListOf<ImageRequest>()
        val disposables = mutableListOf<FakeDisposable>()
        val selection = mutableStateOf<String?>("g3")
        lateinit var scale: LumenScale
        compose.mainClock.autoAdvance = false
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                scale = Lumen.scale
                // (each background has come in at once)
                ArtPrefetch(games, selection.value, enqueue = { request ->
                    sent += request
                    FakeDisposable().also { disposables += it }
                }, backdropLoaded = { selection.value })
            }
        }
        // a held direction: a step every 110 ms never lets the selection settle
        repeat(4) { i ->
            compose.mainClock.advanceTimeBy(110)
            selection.value = "g${2 - i % 2}"
            Snapshot.sendApplyNotifications()
        }
        assertTrue(sent.isEmpty())

        compose.mainClock.advanceTimeBy(ART_PREFETCH_SETTLE_MS + 50)
        // g1 settled: g2, g0, g3 (nearest first), background then cover
        assertEquals(
            listOf("/art/hero2.jpg", "/art/cover2.jpg", "/art/hero0.jpg", "/art/cover0.jpg", "/art/hero3.jpg", "/art/cover3.jpg"),
            sent.map { it.data },
        )
        val cover = Size(
            Dimension(decodePx(scale, LumenSpacing.SPOTLIGHT_TILE, LumenFocus.tile.scale)),
            Dimension(decodePx(scale, LumenSpacing.SPOTLIGHT_TILE, LumenFocus.tile.scale)),
        )
        val sizes = sent.map { kotlinx.coroutines.runBlocking { it.sizeResolver.size() } }
        assertEquals(cover, sizes[1])
        assertTrue(sent.all { it.precision == Precision.INEXACT })

        // moving on cancels what was still loading
        selection.value = "g5"
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()
        assertTrue(disposables.all { it.isDisposed })
    }

    @Test
    fun theWarmingWaitsForTheSelectionsOwnBackground() {
        // the neighbours' backgrounds queued ahead of the selection's in the decoder: it came in seconds late
        val sent = mutableListOf<ImageRequest>()
        val loaded = mutableStateOf<String?>(null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                ArtPrefetch(games, "g3", enqueue = { request -> sent += request; FakeDisposable() }, backdropLoaded = { loaded.value })
            }
        }
        compose.mainClock.advanceTimeBy(ART_PREFETCH_SETTLE_MS + 300)
        assertTrue("nothing before g3's background is in: $sent", sent.isEmpty())
        // another game's background coming in doesn't count
        loaded.value = "g2"
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(100)
        assertTrue(sent.isEmpty())
        loaded.value = "g3"
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("/art/hero4.jpg", sent.first().data)
    }

    @Test
    fun theWarmingGivesUpWaitingForABackgroundThatNeverComes() {
        val sent = mutableListOf<ImageRequest>()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                ArtPrefetch(games, "g3", enqueue = { request -> sent += request; FakeDisposable() }, backdropLoaded = { null })
            }
        }
        compose.mainClock.advanceTimeBy(ART_PREFETCH_SETTLE_MS + ART_PREFETCH_BACKDROP_WAIT_MS - 200)
        assertTrue(sent.isEmpty())
        compose.mainClock.advanceTimeBy(400)
        assertTrue(sent.isNotEmpty())
    }

    @Test
    fun spotlightWarmsTheTileArtAtTheTilesSize() {
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                val scale = Lumen.scale
                val warm = artToWarm(games.take(1), scale, 1920, 1080)
                val px = decodePx(scale, LumenSpacing.SPOTLIGHT_TILE, LumenFocus.tile.scale)
                assertEquals(listOf(ArtWarm("/art/hero0.jpg", 1920, 1080), ArtWarm("/art/cover0.jpg", px, px)), warm)
            }
        }
        compose.waitForIdle()
    }
}
