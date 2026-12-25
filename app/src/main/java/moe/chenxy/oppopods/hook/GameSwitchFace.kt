package moe.chenxy.oppopods.hook

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Use MiLink's own SynergyView. Only correct the mode icon and status line. */
internal object GameSwitchFace {
    private val sessions = WeakHashMap<View, WeakReference<Binding>>()
    fun reset(game: View) { sessions.remove(game)?.get()?.close() }
    fun bind(game: View, active: Boolean) {
        val existing = sessions[game]?.get()
        if (existing != null) { existing.active = active; existing.update(); return }
        fun child(key: String): View? {
            val id = game.resources.getIdentifier(key, "id", game.resources.getResourcePackageName(game.id))
            return if (id == 0) null else game.findViewById(id)
        }
        val icon = child("item_icon") as? ImageView ?: return
        val status = child("item_subtitle") as? TextView ?: return
        val binding = Binding(game, icon, status, active)
        sessions[game] = WeakReference(binding)
        game.addOnAttachStateChangeListener(binding)
        game.viewTreeObserver.addOnPreDrawListener(binding)
        binding.update()
    }
    private class Binding(val game: View, val icon: ImageView, val status: TextView, var active: Boolean) :
        View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private val oldTint = icon.imageTintList
        private val oldColors = status.textColors
        private val oldAlpha = status.alpha
        private val oldDescription = game.stateDescription
        private val onTint = ColorStateList.valueOf(0xff72bdff.toInt())
        private val offTint = ColorStateList.valueOf(0xffeeeeee.toInt())
        fun update() {
            val tint = if (active) onTint else offTint
            val label = if (active) "已开启" else "已关闭"
            if (icon.imageTintList !== tint) icon.imageTintList = tint
            if (status.text.toString() != label) status.text = label
            if (status.currentTextColor != tint.defaultColor) status.setTextColor(tint)
            val opacity = if (active) 1f else 0.82f
            if (status.alpha != opacity) status.alpha = opacity
            if (game.stateDescription != label) game.stateDescription = label
        }
        override fun onPreDraw(): Boolean {
            runCatching { update() }.onFailure { reset(game) }
            return true
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = reset(game)
        fun close() {
            game.removeOnAttachStateChangeListener(this)
            game.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            icon.imageTintList = oldTint
            status.setTextColor(oldColors)
            status.alpha = oldAlpha
            game.stateDescription = oldDescription
        }
    }
}
