package moe.chenxy.oppopods.pods

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView

internal class PopupVideo(ctx: Context) : TextureView(ctx), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var output: Surface? = null
    init {
        isOpaque = false
        surfaceTextureListener = this
    }
    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w).coerceAtMost((360 * resources.displayMetrics.density).toInt())
        setMeasuredDimension(width, resolveSize(width * 312 / 960, h))
    }
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
        releaseAll()
        runCatching {
            output = Surface(texture)
            play(true)
        }.onFailure { hideVideo(it) }
    }
    private fun play(custom: Boolean) {
        val mp = MediaPlayer()
        player = mp
        val external = custom && runCatching {
            val uri = PodImageStore.uri(PodImageSlot.CONNECT_VIDEO)
            context.contentResolver.openFileDescriptor(uri, "r")?.use {
                mp.setDataSource(it.fileDescriptor)
                true
            } ?: false
        }.getOrDefault(false)
        if (!external) {
            if (custom) mp.reset()
            val pkg = "moe.chenxy.oppopods"
            val res = context.packageManager.getResourcesForApplication(pkg)
            val id = res.getIdentifier("boot_connected_state", "raw", pkg)
            res.openRawResourceFd(id).use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        }
        mp.setSurface(output)
        mp.setVolume(0f, 0f)
        mp.isLooping = true
        mp.setOnPreparedListener { p -> if (p === player) runCatching { p.start() }.onFailure { hideVideo(it) } }
        mp.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) Log.i("OppoPods-Popup", "Video first frame, custom=$external")
            false
        }
        mp.setOnErrorListener { p, what, extra ->
            if (p === player) {
                if (external) runCatching { player = null; p.release(); play(false) }.onFailure { hideVideo(it) }
                else hideVideo(IllegalStateException("Decoder $what/$extra"))
            }
            true
        }
        mp.prepareAsync()
    }
    private fun hideVideo(t: Throwable) {
        Log.w("OppoPods-Popup", "Video unavailable", t)
        releaseAll()
        visibility = GONE
    }
    private fun releaseAll() {
        val old = player
        player = null
        runCatching { old?.release() }
        output?.release()
        output = null
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { releaseAll(); return true }
    override fun onDetachedFromWindow() { releaseAll(); super.onDetachedFromWindow() }
}
