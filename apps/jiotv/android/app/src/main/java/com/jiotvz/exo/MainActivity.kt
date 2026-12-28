package com.jiotvz.exo

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Socket
import java.util.Locale

/**
 * The video, with the TV screens (web/static/tv in the server) drawn over it in a transparent page.
 * This side owns the remote: every key goes straight to the page's tvKey(), so nothing depends on
 * which part of the page has focus, and the TV's own keyboard never opens.
 */
@OptIn(UnstableApi::class)
class MainActivity : Activity() {

    private val port = 45299
    private val home = "http://127.0.0.1:$port/static/tv/index.html?v=70"
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private var webView: WebView? = null
    private var player: ExoPlayer? = null
    private var server: Process? = null
    private var pageReady = false
    private var stoppedForBackground = false

    private var item: MediaItem? = null
    private var retried = false
    private var playSeq = 0

    private var louder = false
    private var enhancer: LoudnessEnhancer? = null
    private var enhancerSession = C.AUDIO_SESSION_ID_UNSET

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView = PlayerView(this).apply {
            useController = false
            isFocusable = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        root.addView(playerView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)
        addPage()
        makePlayer()
        startServer()
    }

    // ------------------------------------------------------------------ the page

    @SuppressLint("SetJavaScriptEnabled")
    private fun addPage() {
        webView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isFocusable = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { if (url.startsWith("http")) pageReady = true }

                // Only our own screens may load here: the page can reach the player bridge.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.host != "127.0.0.1"

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) { pageReady = false; main.postDelayed({ webView?.loadUrl(home) }, 1000) }
                }

                // The TV ran short of memory and closed the page: draw it again instead of crashing.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    root.removeView(view); view.destroy(); pageReady = false
                    addPage(); webView?.loadUrl(home)
                    return true
                }
            }
            addJavascriptInterface(Bridge(), "JioTVzExo")
        }
        root.addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun js(code: String) { webView?.evaluateJavascript(code, null) }

    // ------------------------------------------------------------------ the remote

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val name = keyName(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val view = webView
        if (view == null || !pageReady) { if (name == "Back") finish(); return true }
        view.evaluateJavascript("window.tvKey?tvKey('$name',${event.repeatCount > 0}):false") {
            if (name == "Back" && it != "true") finish()
        }
        return true
    }

    private fun keyName(code: Int): String? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> "ArrowUp"
        KeyEvent.KEYCODE_DPAD_DOWN -> "ArrowDown"
        KeyEvent.KEYCODE_DPAD_LEFT -> "ArrowLeft"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "ArrowRight"
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> "Enter"
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> "Back"
        KeyEvent.KEYCODE_DEL -> "Backspace"
        KeyEvent.KEYCODE_MENU -> "ContextMenu"
        KeyEvent.KEYCODE_GUIDE -> "Guide"
        KeyEvent.KEYCODE_INFO -> "Info"
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> "ChannelUp"
        KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> "ChannelDown"
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "MediaPlayPause"
        KeyEvent.KEYCODE_MEDIA_PLAY -> "MediaPlay"
        KeyEvent.KEYCODE_MEDIA_PAUSE -> "MediaPause"
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> (code - KeyEvent.KEYCODE_0).toString()
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> (code - KeyEvent.KEYCODE_NUMPAD_0).toString()
        else -> null
    }

    // ------------------------------------------------------------------ the video

    private fun makePlayer() {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)
            .setConnectTimeoutMs(10000)
            .setReadTimeoutMs(15000)
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36")
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15000, 30000, 1500, 3000).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .build()
            .apply { playWhenReady = true; addListener(events) }
        playerView.player = player
    }

    private val events = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_BUFFERING) js("window.onExoBuffering&&onExoBuffering()")
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            if (!playing) return
            retried = false
            applyLouder()
            Log.i("JioTVz", "playing")
            js("window.onExoPlaying&&onExoPlaying()")
        }

        override fun onTracksChanged(tracks: Tracks) { js("window.onExoTracks&&onExoTracks(${audioTracks(tracks)})") }

        override fun onPlayerError(error: PlaybackException) {
            val p = player ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                p.seekToDefaultPosition(); p.prepare(); p.play()
                return
            }
            val again = item
            if (!retried && again != null) {
                retried = true
                val seq = playSeq
                main.postDelayed({ if (seq == playSeq) { p.setMediaItem(again); p.prepare(); p.play() } }, 250)
                return
            }
            Log.w("JioTVz", "failed: ${error.errorCodeName}")
            js("window.onExoError&&onExoError(${error.errorCode})")
        }
    }

    /** One entry per audio language or description, numbered as "group:track" for selectAudio. */
    private fun audioTracks(tracks: Tracks): JSONArray {
        val out = JSONArray()
        val names = HashSet<String>()
        tracks.groups.forEachIndexed { g, group ->
            if (group.type != C.TRACK_TYPE_AUDIO) return@forEachIndexed
            for (t in 0 until group.length) {
                if (!group.isTrackSupported(t)) continue
                val f = group.getTrackFormat(t)
                val language = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
                val name = listOfNotNull(language, f.label?.takeIf { !it.equals(language, true) }).joinToString(", ")
                    .ifBlank { "Track ${names.size + 1}" }
                if (!names.add(name) && !group.isTrackSelected(t)) continue          // the same language at another bitrate
                val entry = JSONObject().put("id", "$g:$t").put("name", name).put("on", group.isTrackSelected(t))
                val same = (0 until out.length()).firstOrNull { out.getJSONObject(it).getString("name") == name }
                if (same != null) out.put(same, entry) else out.put(entry)
            }
        }
        return out
    }

    private fun applyLouder() {
        val session = player?.audioSessionId ?: return
        if (!louder) { try { enhancer?.enabled = false } catch (_: Exception) {}; return }
        if (session == C.AUDIO_SESSION_ID_UNSET || session <= 0) return
        if (enhancerSession != session) releaseLouder()
        enhancerSession = session
        try {
            if (enhancer == null) enhancer = LoudnessEnhancer(session).apply { setTargetGain(500) }
            enhancer?.enabled = true
        } catch (_: Exception) { /* this TV has no such effect */ }
    }

    private fun releaseLouder() {
        try { enhancer?.release() } catch (_: Exception) {}
        enhancer = null
        enhancerSession = C.AUDIO_SESSION_ID_UNSET
    }

    private fun cleanUrl(raw: String): String {
        var u = raw.trim().replace("&amp;", "&").replace("\\u0026", "&").replace("\\/", "/")
        while (u.contains("://127.0.0.1:$port//")) u = u.replace("://127.0.0.1:$port//", "://127.0.0.1:$port/")
        return u
    }

    private fun halt() {
        playSeq++; item = null
        player?.stop(); player?.clearMediaItems()
    }

    inner class Bridge {
        private fun ui(action: () -> Unit) = runOnUiThread(action)

        @JavascriptInterface fun play(stream: String, license: String) = ui {
            if (stoppedForBackground) return@ui
            val url = cleanUrl(stream)
            val licenseUrl = cleanUrl(license)
            val lower = url.lowercase(Locale.ROOT)
            val p = player ?: return@ui
            halt(); retried = false
            val b = MediaItem.Builder().setUri(Uri.parse(url))
            if (licenseUrl.isNotBlank() || ".mpd" in lower) b.setMimeType(MimeTypes.APPLICATION_MPD)
            else if (".m3u8" in lower || "hls" in lower || "live" in lower) b.setMimeType(MimeTypes.APPLICATION_M3U8)
            if (licenseUrl.isNotBlank()) b.setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID).setLicenseUri(licenseUrl).setMultiSession(true).build())
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverrides().build()
            item = b.build().also { p.setMediaItem(it) }
            p.prepare(); p.play()
        }

        @JavascriptInterface fun stop() = ui { halt() }
        @JavascriptInterface fun setPaused(paused: Boolean) = ui {
            player?.let { if (paused) it.pause() else { it.seekToDefaultPosition(); it.play() } }
        }
        @JavascriptInterface fun setResizeMode(mode: String) = ui {
            playerView.resizeMode = when (mode) {
                "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }
        /** Moves the video into a window of the guide; the numbers are parts of the screen. All of it: 0, 0, 1, 1. */
        @JavascriptInterface fun setWindow(box: String) = ui {
            val b = box.split(",").mapNotNull { it.toFloatOrNull() }
            if (b.size != 4) return@ui
            val full = b[2] >= 1f
            playerView.layoutParams = if (full) FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            else FrameLayout.LayoutParams((b[2] * root.width).toInt(), (b[3] * root.height).toInt()).apply {
                leftMargin = (b[0] * root.width).toInt(); topMargin = (b[1] * root.height).toInt()
            }
        }
        @JavascriptInterface fun setVolumeStabilizer(on: Boolean) = ui { louder = on; applyLouder() }
        @JavascriptInterface fun setAwake(on: Boolean) = ui {
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        @JavascriptInterface fun selectAudio(id: String) = ui {
            val p = player ?: return@ui
            val at = id.split(":").mapNotNull { it.toIntOrNull() }
            val group = p.currentTracks.groups.getOrNull(at.firstOrNull() ?: -1) ?: return@ui
            val track = at.getOrNull(1)?.takeIf { it < group.length } ?: return@ui
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track)).build()
        }
    }

    // ------------------------------------------------------------------ the server

    private fun startServer() {
        Thread {
            try {
                val bin = File(applicationInfo.nativeLibraryDir, "libjiotvgo.so")
                val pb = ProcessBuilder(bin.absolutePath, "serve", "--host", "127.0.0.1", "--port", port.toString())
                pb.environment().apply {
                    put("HOME", filesDir.absolutePath)
                    put("JTVZ_DNS", "8.8.8.8:53,1.1.1.1:53")
                }
                pb.directory(filesDir)
                pb.redirectErrorStream(true)
                val process = pb.start()
                server = process
                // Read its output so it can never stall on a full pipe; it keeps its own log file.
                Thread { try { process.inputStream.use { s -> val b = ByteArray(4096); while (s.read(b) >= 0) { /* dropped */ } } } catch (_: Exception) {} }.start()
                for (i in 0 until 100) {
                    try { Socket("127.0.0.1", port).close(); break } catch (_: Exception) { Thread.sleep(100) }
                }
            } catch (e: Exception) {
                android.util.Log.e("JioTVz", "server did not start", e)
            }
            runOnUiThread { webView?.loadUrl(home) }
        }.start()
    }

    // ------------------------------------------------------------------ leaving and coming back

    override fun onStop() {
        super.onStop()
        stoppedForBackground = true          // no sound behind Home or another app
        halt()
    }

    override fun onStart() {
        super.onStart()
        if (!stoppedForBackground) return
        stoppedForBackground = false
        js("window.tvResume&&tvResume()")
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        releaseLouder()
        player?.release(); player = null
        webView?.destroy(); webView = null
        server?.destroy()
        super.onDestroy()
    }
}
