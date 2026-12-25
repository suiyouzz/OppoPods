package moe.chenxy.oppopods.pods

import android.content.Context
import android.view.*
import android.widget.*
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams

internal fun fastConnectBatteryRow(ctx: Context, left: PodParams?, right: PodParams?, box: PodParams?): View {
    fun id(key: String, kind: String = "id") = ctx.resources.getIdentifier(key, kind, ctx.packageName).also { check(it != 0) { key } }
    val template = LayoutInflater.from(ctx).inflate(id("fc_tws_airdots_dialog", "layout"), null)
    val dark = (ctx.resources.configuration.uiMode and 0x30) == 0x20
    val ink = if (dark) 0xffeeeeee.toInt() else 0xff333337.toInt()
    fun dp(n: Int) = (ctx.resources.displayMetrics.density * n + .5f).toInt()
    val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
    fun take(key: String): View {
        val view = checkNotNull(template.findViewById<View>(id(key)))
        (view.parent as ViewGroup).removeView(view)
        view.visibility = View.VISIBLE
        return view
    }
    fun add(key: String, label: String, pod: PodParams?) {
        if (pod == null || !pod.isConnected || pod.battery !in 1..100) {
            row.addView(TextView(ctx).apply { text = "$label\n--%"; gravity = Gravity.CENTER; setTextColor(ink) }, LinearLayout.LayoutParams(0, -2, 1f))
            return
        }
        val cell = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        fun text(suffix: String, value: String) = (take("textView$key$suffix") as TextView).apply {
            text = value; setTextColor(ink); textSize = 14f; gravity = Gravity.CENTER; setPadding(0, 0, 0, 0)
        }
        cell.addView(text("", label), -2, -2)
        val band = ((pod.battery + 10) / 20) * 20
        val name = "fc_0001_battery_" + (if (dark) "dark_" else "") + band
        val icon = take("imageView${key}Battery") as ImageView
        icon.setImageResource(id(name, "drawable"))
        val line = LinearLayout(ctx).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }
        line.addView(icon, dp(25), dp(11))
        if (pod.isCharging) line.addView(take("imageView${key}Charge"), dp(6), dp(11))
        line.addView(text("BatteryPercent", "${pod.battery}%"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) })
        cell.addView(line, -2, -2)
        row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
    }
    add("HeadsetL", "左耳", left); add("Box", "充电盒", box); add("HeadsetR", "右耳", right)
    return row
}
