package moe.chenxy.oppopods.pods

import android.annotation.SuppressLint
import android.app.Dialog
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import moe.chenxy.oppopods.utils.canShowConnectionUi
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.WindowManager
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsPrefsKey
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.batteryStatusCompat

/** Use the host's PairingAlertActivity dialog only. Never start the pairing state machine. */
@SuppressLint("MissingPermission", "StaticFieldLeak")
internal object NativeConnectionPopup : BroadcastReceiver() {
    const val ACTION = "chen.action.oppopods.NATIVE_CONNECTED_DIALOG"
    private const val TAG = "OppoPods-Popup"
    private val main = Handler(Looper.getMainLooper())
    private var host: Context? = null
    private var current: Dialog? = null
    private var target: BluetoothDevice? = null
    private var lastSession = -1L
    private var lastScreenOff = -1L
    private var refresh: ((Intent) -> Unit)? = null
    private val close = Runnable {
        runCatching { current?.dismiss() }
        refresh = null
        current = null
        target = null
    }

    fun register(context: Context) {
        if (host != null) return
        runCatching {
            val app = context.applicationContext ?: context
            // Both Bluetooth packages share the Bluetooth UID on supported ROMs.
            check(app.packageManager.getPackageUid("com.android.bluetooth", 0) == android.os.Process.myUid())
            val filter = IntentFilter(ACTION).apply {
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            app.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED)
            host = app
        }.onFailure { Log.w(TAG, "Native dialog receiver unavailable", it) }
    }

    fun unregister() {
        runCatching { host?.unregisterReceiver(this) }
        host = null
        main.removeCallbacks(close)
        if (Looper.myLooper() == Looper.getMainLooper()) close.run() else main.post(close)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = host ?: return
        runCatching {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                lastScreenOff = SystemClock.elapsedRealtime()
                return close.run()
            }
            val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            if (intent.action != ACTION) {
                if (device == target) close.run()
                return
            }
            check(SystemClock.elapsedRealtime() - intent.getLongExtra("sent_at", -10000L) in 0L..3000L)
            check(device.bondState == BluetoothDevice.BOND_BONDED)
            if (!app.canShowConnectionUi()) return
            check(Settings.canDrawOverlays(app)) { "Xiaomi Bluetooth lacks overlay permission" }
            val session = intent.getLongExtra("popup_session", intent.getLongExtra("sent_at", 0L))
            if (session <= lastScreenOff) return
            val early = intent.getBooleanExtra("popup_early", false)
            if (session <= lastSession) {
                if (session == lastSession && !early && target == device && current?.isShowing == true) refresh?.invoke(intent)
                return
            }
            val status = intent.batteryStatusCompat() ?: if (early) moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams() else return
            fun level(label: String, pod: PodParams?) = pod?.takeIf {
                it.isConnected && it.battery in 1..100
            }?.let { "$label ${it.battery}%" }
            val ears = listOfNotNull(level("左耳", status.left), level("右耳", status.right))
            if (!early && ears.isEmpty()) return
            val levels = ears + listOfNotNull(level("充电盒", status.case))
            val name = device.alias?.takeIf { it.isNotBlank() } ?: device.name ?: return
            val seconds = intent.getIntExtra(OppoPodsPrefsKey.CONNECTION_POPUP_DISMISS_SECONDS, 0)
            if (seconds !in OppoPodsPrefsKey.CONNECTION_POPUP_DISMISS_SECOND_OPTIONS) return
            val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            val display = app.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            val windowContext = app.createDisplayContext(display).createWindowContext(type, null)
            val cls = app.classLoader.loadClass("miuix.appcompat.app.PairingDialog")
            // PairingDialog inflates its feedback view with the caller's theme, not the dialog's.
            val fastConnect = android.content.ComponentName(app.packageName,
                "com.android.bluetooth.ble.app.fastconnect.MiuiFastConnectActivity")
            val themeId = runCatching { app.packageManager.getActivityInfo(fastConnect, 0).theme }
                .getOrNull()?.takeIf { it != 0 }
                ?: app.resources.getIdentifier("Theme.DayNight", "style", app.packageName)
            check(themeId != 0) { "FastConnect theme unavailable" }
            val themed = android.view.ContextThemeWrapper(windowContext, themeId)
            val dialog = cls.getConstructor(Context::class.java).newInstance(themed) as Dialog
            dialog.window?.setType(type) ?: return
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            var update: ((Intent) -> Unit)? = null
            val hasRow = runCatching {
                val column = android.widget.LinearLayout(themed).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER_HORIZONTAL
                    val product = intent.getStringExtra("popup_product").orEmpty().uppercase()
                        .takeIf { it.matches(Regex("[0-9A-F]{6}")) }
                        ?: DeviceModelRegistry.byDeviceName(app, device.name ?: name)?.modelId
                    val color = intent.getIntExtra("popup_color", -1)
                    if (!product.isNullOrBlank()) addView(PopupArtwork(themed, product, color), -1, (112 * resources.displayMetrics.density).toInt())
                }
                val row = runCatching { fastConnectBatteryRow(themed, status.left, status.right, status.case) }
                    .onFailure { Log.w(TAG, "Battery layout unavailable", it) }.getOrNull()
                if (row != null) column.addView(row, -1, -2)
                var previous = row
                update = { data ->
                    data.batteryStatusCompat()?.let { fresh ->
                        val next = fastConnectBatteryRow(themed, fresh.left, fresh.right, fresh.case)
                        previous?.let { column.removeView(it) }
                        column.addView(next, -1, -2)
                        previous = next
                        Log.i(TAG, "Battery updated +${SystemClock.elapsedRealtime() - session}ms")
                    }
                }
                cls.getMethod("setCustomView", android.view.View::class.java).invoke(dialog, column)
                row != null
            }.onFailure { Log.w(TAG, "Video slot unavailable", it) }.getOrDefault(false)
            dialog.setTitle(name)
            cls.getMethod("setMessage", CharSequence::class.java).invoke(dialog, if (hasRow) "已连接" else "已连接\n${levels.joinToString("  ")}")
            runCatching {
                cls.getMethod("setButton", Integer.TYPE, CharSequence::class.java, java.lang.Boolean.TYPE, DialogInterface.OnClickListener::class.java)
                    .invoke(dialog, -1, "完成", true, DialogInterface.OnClickListener { _, _ -> dialog.dismiss() })
            }.onFailure { Log.w(TAG, "Done button unavailable", it) }
            cls.getMethod("setCloseClickListener", DialogInterface.OnClickListener::class.java)
                .invoke(dialog, DialogInterface.OnClickListener { _, _ -> dialog.dismiss() })
            dialog.setCanceledOnTouchOutside(true)
            check(BluetoothDevice::class.java.getMethod("isConnected").invoke(device) == true)
            main.removeCallbacks(close)
            close.run()
            runCatching { cls.getMethod("setCustomViewVerticalCenterEnabled", Boolean::class.javaPrimitiveType).invoke(dialog, false) }
            if (!app.canShowConnectionUi()) return
            dialog.show()
            runCatching {
                fun part(key: String) = dialog.findViewById<android.view.View>(app.resources.getIdentifier(key, "id", app.packageName))
                val panel = checkNotNull(part("parentPanel"))
                val density = panel.resources.displayMetrics.density
                val dark = (panel.resources.configuration.uiMode and 0x30) == 0x20
                val card = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 28f * density
                    setColor(if (dark) 0xff222225.toInt() else 0xfffafafa.toInt())
                }
                fun applyCard() {
                    panel.background = card
                    panel.clipToOutline = true
                    panel.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                }
                applyCard()
                panel.post { if (panel.isAttachedToWindow) runCatching { applyCard() } }
                (part("pairingTitle") as? android.widget.TextView)?.apply {
                    setTextColor(if (dark) android.graphics.Color.WHITE else 0xff18181b.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setAutoSizeTextTypeUniformWithConfiguration(14, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }
                (part("pairingMessage") as? android.widget.TextView)?.apply {
                    setTextColor(if (dark) 0xffeeeeee.toInt() else 0xff414145.toInt())
                    gravity = android.view.Gravity.CENTER
                    textSize = 15f
                }
                part("pairingCustom")?.let { slot ->
                    slot.setPadding(0, (16 * density).toInt(), 0, (12 * density).toInt())
                }
                Log.i(TAG, "Opaque pairing panel applied")
            }.onFailure { Log.w(TAG, "Panel style unavailable", it) }
            lastSession = session
            refresh = update
            dialog.window?.decorView?.viewTreeObserver?.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    dialog.window?.decorView?.viewTreeObserver?.removeOnPreDrawListener(this)
                    Log.i(TAG, "Dialog preDraw early=$early +${SystemClock.elapsedRealtime() - session}ms")
                    return true
                }
            })
            current = dialog
            target = device
            main.postDelayed(close, seconds * 1000L)
        }.onFailure { Log.w(TAG, "Native connected dialog skipped", it) }
    }
}
