/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.components.player

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.util.UnstableApi

@android.annotation.SuppressLint("InflateParams")
@UnstableApi
@Composable
fun VideoPlayerView(
    player: Player,
    modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    keepScreenOn: Boolean = false,
    useTextureView: Boolean = false
) {
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> playerView?.onResume()
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> playerView?.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = { context ->
            val view = if (useTextureView) {
                android.view.LayoutInflater.from(context)
                    .inflate(com.arslandaim.playtube.R.layout.view_inline_player, null, false) as PlayerView
            } else {
                PlayerView(context)
            }
            view.apply {
                this.player = player
                this.keepScreenOn = keepScreenOn
                this.resizeMode = resizeMode
                useController = false
                setKeepContentOnPlayerReset(true)
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                subtitleView?.visibility = android.view.View.GONE
                playerView = this
            }
        },
        update = { view ->
            if (view.player != player) {
                view.player = player
            }
            if (view.keepScreenOn != keepScreenOn) {
                view.keepScreenOn = keepScreenOn
            }
            if (view.resizeMode != resizeMode) {
                view.resizeMode = resizeMode
            }
            view.subtitleView?.visibility = android.view.View.GONE
        },
        onRelease = { view ->
            view.keepScreenOn = false
            view.player = null
            playerView = null
        },
        modifier = modifier
    )
}

/**
 * TextureView-backed PlayerView designed specifically for inline scrolling feed cards.
 * Prevents SurfaceView window hole-punching, supports smooth alpha crossfades over thumbnails,
 * and clips cleanly to card corners during LazyColumn / LazyVerticalGrid scrolling.
 */
@android.annotation.SuppressLint("InflateParams")
@UnstableApi
@Composable
fun InlineVideoPlayerView(
    player: Player,
    modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    keepScreenOn: Boolean = false
) {
    AndroidView(
        factory = { context ->
            (android.view.LayoutInflater.from(context)
                .inflate(com.arslandaim.playtube.R.layout.view_inline_player, null, false) as PlayerView)
                .apply {
                    this.player = player
                    this.keepScreenOn = keepScreenOn
                    this.resizeMode = resizeMode
                    useController = false
                    setKeepContentOnPlayerReset(false)
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    subtitleView?.visibility = android.view.View.GONE
                }
        },
        update = { view ->
            if (view.player != player) {
                view.player = player
            }
            if (view.keepScreenOn != keepScreenOn) {
                view.keepScreenOn = keepScreenOn
            }
            if (view.resizeMode != resizeMode) {
                view.resizeMode = resizeMode
            }
            view.subtitleView?.visibility = android.view.View.GONE
        },
        onRelease = { view ->
            view.keepScreenOn = false
            view.player = null
        },
        modifier = modifier
    )
}
