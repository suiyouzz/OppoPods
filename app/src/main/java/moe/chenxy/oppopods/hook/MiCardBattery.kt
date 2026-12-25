package moe.chenxy.oppopods.hook

import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams
import java.util.WeakHashMap

/** Called on the UI thread after MiLink binds the HeadSetsDetail title. */
internal object MiCardBattery {
    // Keep only values, not views. If MiLink rebinds a property, its newer value wins on restore.
    private class Overrides<T : Any> {
        private val changes = WeakHashMap<View, Pair<T, T>>()

        fun update(view: View, current: T, wanted: T?, write: (T) -> Unit) {
            val previous = changes[view]?.takeIf { it.second == current }
            if (wanted == null) {
                changes.remove(view)
                if (previous != null && current != previous.first) write(previous.first)
            } else if (current != wanted) {
                changes[view] = (previous?.first ?: current) to wanted
                write(wanted)
            }
        }
    }

    private val visibility = Overrides<Int>()
    private val labels = Overrides<String>()
    private val colors = Overrides<ColorStateList>()
    private val low = ColorStateList.valueOf(0xffef4444.toInt())

    private fun View.show(enabled: Boolean?) {
        val target = enabled?.let { if (it) View.VISIBLE else View.GONE }
        MiCardBattery.visibility.update(this, this.visibility, target) { this.visibility = it }
    }

    private fun PodParams?.valid() = this?.takeIf { it.isConnected && it.battery in 0..100 }

    fun apply(root: View, battery: BatteryParams) {
        // Both title orientations include circulate_card_headset_device_battery_view.
        // Resolve names rather than pinning the numeric IDs to one MiLink build.
        fun View.child(name: String): View? {
            val id = resources.getIdentifier(name, "id", "com.milink.service")
            return if (id == 0) null else findViewById<View>(id)
        }
        val container = root.child("headset_battery_container") ?: return
        val row = container.child("headset_battery_view") ?: return
        val single = container.child("single_headset_battery_view") ?: return
        val left = battery.left.valid()
        val right = battery.right.valid()
        val box = battery.case.valid()
        val active = left != null || right != null || box != null

        // Validate the entire native row before hiding the single-battery fallback.
        fun bind(key: String, pod: PodParams?): (() -> Unit)? {
            val icon = row.child("${key}_battery_icon") ?: return null
            val text = row.child("${key}_battery_text") as? TextView ?: return null
            val bolt = row.child("${key}_charging_icon") ?: return null
            return {
                val visible = if (active) pod != null else null
                icon.show(visible)
                text.show(visible)
                bolt.show(if (active) pod?.isCharging == true else null)
                labels.update(text, text.text.toString(), pod?.let { "${it.battery}%" }) { text.text = it }
                val tint = if (pod != null && pod.battery <= 20) low else null
                colors.update(text, text.textColors, tint) { text.setTextColor(it) }
            }
        }
        val bindLeft = bind("left_ear", left) ?: return
        val bindRight = bind("right_ear", right) ?: return
        val bindCase = bind("case", box) ?: return
        bindLeft()
        bindRight()
        bindCase()
        single.show(if (active) false else null)
        row.show(if (active) true else null)
        container.show(if (active) true else null)
    }
}
