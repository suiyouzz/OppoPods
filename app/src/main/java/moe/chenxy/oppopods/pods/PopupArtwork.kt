package moe.chenxy.oppopods.pods

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.widget.ImageView
import android.widget.LinearLayout
import java.lang.ref.WeakReference
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class PopupArtwork(ctx: Context, private val product: String, private val color: Int) : LinearLayout(ctx) {
    private var movie: AnimatedImageDrawable? = null
    private var request: Request? = null
    private var pending = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        visibility = VISIBLE
        repeat(3) { addSlot(it) }
        val resolver = (context.applicationContext ?: context).contentResolver
        val batch = Request(this, resolver, "content://${PodImageStore.AUTHORITY}/popup/$product/$color/")
        request = batch
        pending = 4
        batch.load("animated_model", 1, animate = true)
        batch.load("left", 0)
        batch.load("right", 2)
        // decodeBitmap extracts frame zero independently of the live animation.
        batch.load("animated_model", 1)
    }

    private fun addSlot(index: Int) {
        val pad = ((if (index == 1) 0 else 6) * resources.displayMetrics.density).toInt()
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(pad, pad, pad, pad)
            alpha = 0f
        }, LayoutParams(0, -1, 1f))
    }

    private fun accept(batch: Request, slot: String, index: Int, bitmap: Bitmap?, motion: AnimatedImageDrawable?) {
        if (request !== batch || !isAttachedToWindow) return
        pending--
        if (slot == "detail" && bitmap != null) {
            removeAllViews()
            addSlot(0)
        }
        val image = getChildAt(index) as ImageView
        val first = image.drawable == null
        if (motion != null) {
            movie = motion
            image.setImageDrawable(motion)
            motion.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            motion.start()
        } else if (first && bitmap != null) {
            image.setImageBitmap(bitmap)
        }
        if (first && image.drawable != null) {
            image.animate().alpha(1f).setDuration(100L).start()
            Log.i(TAG, "Artwork $product color=$color slot=$slot ready=${batch.elapsed()}ms")
        }
        if (pending != 0) return
        if (slot != "box" && slot != "detail" && (getChildAt(1) as ImageView).drawable == null) {
            pending = 1
            batch.load("box", 1)
            return
        }
        val count = (0 until childCount).count { (getChildAt(it) as ImageView).drawable != null }
        if (count == 0 && slot != "detail") {
            pending = 1
            batch.load("detail", 0)
            return
        }
        if (count == 0) visibility = GONE
        Log.i(TAG, "Artwork $product color=$color images=$count animated=${movie != null} total=${batch.elapsed()}ms")
    }

    override fun onDetachedFromWindow() {
        request?.cancel()
        request = null
        movie?.stop()
        movie = null
        for (i in 0 until childCount) {
            val image = getChildAt(i) as ImageView
            image.animate().cancel()
            image.setImageDrawable(null)
        }
        removeAllViews()
        super.onDetachedFromWindow()
    }

    // Workers retain only the application resolver and a weak reference to the window's view.
    private class Request(view: PopupArtwork, private val resolver: ContentResolver, private val base: String) {
        private val owner = WeakReference(view)
        private val started = SystemClock.elapsedRealtime()
        private val jobs = mutableListOf<Future<*>>()
        fun elapsed() = SystemClock.elapsedRealtime() - started

        fun load(slot: String, index: Int, animate: Boolean = false) {
            val uri = Uri.parse(base + slot)
            if (!animate) {
                cache.get(uri)?.let {
                    owner.get()?.accept(this, slot, index, it, null)
                    return
                }
            }
            jobs.add(pool.submit {
                if (owner.get() == null) return@submit
                var bitmap: Bitmap? = null
                var motion: AnimatedImageDrawable? = null
                try {
                    val source = ImageDecoder.createSource(resolver, uri)
                    if (animate) {
                        motion = ImageDecoder.decodeDrawable(source, resize) as? AnimatedImageDrawable
                    } else {
                        bitmap = ImageDecoder.decodeBitmap(source, resize).also { cache.put(uri, it) }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Artwork unavailable $slot: ${e.javaClass.simpleName}")
                }
                if (owner.get() != null) main.post {
                    owner.get()?.accept(this, slot, index, bitmap, motion)
                }
            })
        }

        fun cancel() {
            owner.clear()
            jobs.forEach { it.cancel(true) }
            jobs.clear()
            pool.purge()
        }
    }

    private companion object {
        const val TAG = "OppoPods-Popup"
        val main = Handler(Looper.getMainLooper())
        val pool = ThreadPoolExecutor(4, 4, 15L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>(),
            java.util.concurrent.ThreadFactory { Thread(it, "OppoPods-artwork") }
        ).apply { allowCoreThreadTimeOut(true) }
        val cache = object : LruCache<Uri, Bitmap>(8 * 1024 * 1024) {
            override fun sizeOf(key: Uri, value: Bitmap) = value.allocationByteCount
        }
        val resize = ImageDecoder.OnHeaderDecodedListener { decoder, info, _ ->
            val ratio = minOf(1f, 540f / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * ratio).toInt().coerceAtLeast(1),
                (info.size.height * ratio).toInt().coerceAtLeast(1))
        }
    }
}
