package app.lifeos.overlay

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.lifeos.R
import app.lifeos.data.ActionStatus
import app.lifeos.lifeApp
import app.lifeos.notifications.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Keeps the assistant bubble on screen over every app (WhatsApp included).
 * Tap: quick chat. Long-press: start voice. Drag: move; drop on ✕ to hide.
 */
class BubbleService : Service() {
    companion object {
        private const val NOTIF_ID = 7301
        private const val ACTION_HIDE = "app.lifeos.bubble.HIDE"
        private const val PREFS = "bubble"
    }

    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var badge: TextView? = null
    private var closeTarget: View? = null
    private lateinit var params: WindowManager.LayoutParams
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        // Android may refuse a foreground start (e.g. restarted from the background); then just stop.
        if (runCatching { startInForeground() }.isFailure || !Overlay.canDraw(this)) { stopSelf(); return }
        addBubble()
        val c = lifeApp.container
        scope.launch { Overlay.appInFront.collect { inApp -> bubble?.visibility = if (inApp) View.GONE else View.VISIBLE } }
        scope.launch {
            c.db.ai().actions().map { l -> l.count { it.status == ActionStatus.PENDING } }.distinctUntilChanged().collect { n ->
                badge?.apply { text = n.toString(); visibility = if (n > 0) View.VISIBLE else View.GONE }
            }
        }
        scope.launch { c.settings.settings.map { it.floatingBubble }.distinctUntilChanged().collect { if (!it) stopSelf() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) { turnOff(); return START_NOT_STICKY }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        bubble?.let { runCatching { wm.removeView(it) } }
        hideCloseTarget()
        bubble = null
        super.onDestroy()
    }

    private fun turnOff() {
        val c = lifeApp.container
        c.scope.launch { c.settings.update { it.copy(floatingBubble = false) } }
        stopSelf()
    }

    private fun startInForeground() {
        val open = PendingIntent.getActivity(this, 1, Intent(this, QuickAssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val hide = PendingIntent.getService(this, 2, Intent(this, BubbleService::class.java).setAction(ACTION_HIDE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, Notifier.CH_BUBBLE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("העוזר הצף פעיל")
            .setContentText("לחיצה על הכפתור פותחת את העוזר, לחיצה ארוכה מתחילה הקלטה.")
            .setContentIntent(open)
            .addAction(0, "הסתרת הכפתור", hide)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).roundToInt()

    private fun screen(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        else resources.displayMetrics.let { it.widthPixels to it.heightPixels }

    private fun overlayParams(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    )

    private fun buildBubble(): FrameLayout {
        val size = dp(60)
        val root = FrameLayout(this)
        val circle = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1E2A4A.toInt(), 0xFF3B4F8C.toInt())).apply {
                shape = GradientDrawable.OVAL; setStroke(dp(2), 0xFFE2B857.toInt())
            }
            elevation = dp(8).toFloat()
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_bubble_sparkle) }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        }
        root.addView(circle, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        val mic = ImageView(this).apply {
            setImageResource(R.drawable.ic_bubble_mic)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE2B857.toInt()) }
            elevation = dp(9).toFloat()
        }
        root.addView(mic, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.BOTTOM or Gravity.LEFT))
        badge = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 11f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFC62828.toInt()) }
            elevation = dp(9).toFloat(); visibility = View.GONE
        }
        root.addView(badge, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.LEFT))
        root.contentDescription = "העוזר של LIFE OS. לחיצה ארוכה להקלטה"
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val view = buildBubble()
        val size = dp(64)
        val (sw, sh) = screen()
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        params = overlayParams(size, size).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("x", sw - size - dp(8))
            y = prefs.getInt("y", (sh * 0.6f).toInt())
        }
        clamp()

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var dragging = false; var longFired = false
        val longPress = Runnable {
            longFired = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            open(voice = true)
        }
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    dragging = false; longFired = false
                    main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && !longFired && hypot(dx, dy) > slop) {
                        dragging = true; main.removeCallbacks(longPress); showCloseTarget()
                    }
                    if (dragging) {
                        params.x = startX + dx.toInt(); params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(view, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    if (dragging) {
                        hideCloseTarget()
                        if (overCloseTarget()) { turnOff(); return@setOnTouchListener true }
                        val (w, _) = screen()
                        params.x = if (params.x + size / 2 < w / 2) dp(4) else w - size - dp(4)
                        clamp()
                        runCatching { wm.updateViewLayout(view, params) }
                        prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                    } else if (!longFired) {
                        open(voice = false)
                    }
                }
                MotionEvent.ACTION_CANCEL -> { main.removeCallbacks(longPress); hideCloseTarget() }
            }
            true
        }
        wm.addView(view, params)
        bubble = view
        if (Overlay.appInFront.value) view.visibility = View.GONE
    }

    private fun clamp() {
        val (w, h) = screen()
        params.x = params.x.coerceIn(0, (w - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(dp(24), (h - params.height - dp(48)).coerceAtLeast(dp(24)))
    }

    private fun showCloseTarget() {
        if (closeTarget != null) return
        val size = dp(56)
        val v = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xCC000000.toInt()) }
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_bubble_close) }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
            contentDescription = "גררו לכאן כדי להסתיר"
        }
        val p = overlayParams(size, size).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { wm.addView(v, p); closeTarget = v }
    }

    private fun hideCloseTarget() {
        closeTarget?.let { runCatching { wm.removeView(it) } }
        closeTarget = null
    }

    private fun overCloseTarget(): Boolean {
        val (w, h) = screen()
        val cx = params.x + params.width / 2f; val cy = params.y + params.height / 2f
        val tx = w / 2f; val ty = h - dp(48) - dp(28).toFloat()
        return hypot(cx - tx, cy - ty) < dp(80)
    }

    private fun open(voice: Boolean) {
        startActivity(Intent(this, QuickAssistantActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(QuickAssistantActivity.EXTRA_VOICE, voice))
    }
}
