package com.emlanis.floatingticker

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class FloatingTickerService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: View
    private lateinit var layoutParams: WindowManager.LayoutParams

    private lateinit var hiddenWebView: WebView
    private lateinit var tvBtcPrice: TextView
    private lateinit var tvEthPrice: TextView
    private lateinit var tvBtcTrend: TextView
    private lateinit var tvEthTrend: TextView
    private lateinit var tvSubStatus: TextView
    private lateinit var statusDot: View

    private val handler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private var lastBtcNum: Double? = null
    private var lastEthNum: Double? = null
    private var lastSuccessMs: Long = 0L
    private var pageReady: Boolean = false
    private var lastAuthRequestMs: Long = 0L
    private var consecutiveAuthCount: Int = 0

    private val pollRunnable = object : Runnable {
        override fun run() {
            pollRates()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startInForeground()
        setupOverlayView()
        setupHiddenWebView()
        TickerState.updateRunning(true)
        lastSuccessMs = System.currentTimeMillis()
        handler.postDelayed(pollRunnable, 1200L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RELOAD_URL && ::hiddenWebView.isInitialized) {
            hiddenWebView.loadUrl(TickerPrefs.getUrl(this))
        }
        return START_STICKY
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingTickerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openAppIntent)
            .addAction(0, "Close", stopIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun setupOverlayView() {
        floatingView = LayoutInflater.from(this).inflate(R.layout.floating_ticker, null)

        val (savedX, savedY) = TickerPrefs.getOverlayPosition(this)
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        hiddenWebView = floatingView.findViewById(R.id.hiddenWebView)
        tvBtcPrice = floatingView.findViewById(R.id.tvBtcPrice)
        tvEthPrice = floatingView.findViewById(R.id.tvEthPrice)
        tvBtcTrend = floatingView.findViewById(R.id.tvBtcTrend)
        tvEthTrend = floatingView.findViewById(R.id.tvEthTrend)
        tvSubStatus = floatingView.findViewById(R.id.tvSubStatus)
        statusDot = floatingView.findViewById(R.id.statusDot)

        val floatingCard = floatingView.findViewById<View>(R.id.floatingCard)
        val btnExpand = floatingView.findViewById<ImageView>(R.id.btnExpand)
        val btnRefresh = floatingView.findViewById<ImageView>(R.id.btnRefresh)
        val btnClose = floatingView.findViewById<ImageView>(R.id.btnClose)

        btnExpand.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(intent)
        }

        btnRefresh.setOnClickListener {
            setDotColor(COLOR_AMBER)
            tvSubStatus.text = "Refreshing..."
            hiddenWebView.reload()
        }

        btnClose.setOnClickListener {
            stopSelf()
        }

        floatingCard.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var dragging = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = layoutParams.x
                        initialY = layoutParams.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        dragging = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (abs(dx) > 6 || abs(dy) > 6) {
                            dragging = true
                        }
                        if (dragging) {
                            val dm = resources.displayMetrics
                            val maxX = (dm.widthPixels - floatingView.width).coerceAtLeast(0)
                            val maxY = (dm.heightPixels - floatingView.height).coerceAtLeast(0)
                            layoutParams.x = (initialX + dx).coerceIn(0, maxX)
                            layoutParams.y = (initialY + dy).coerceIn(0, maxY)
                            windowManager.updateViewLayout(floatingView, layoutParams)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragging) {
                            TickerPrefs.saveOverlayPosition(
                                this@FloatingTickerService,
                                layoutParams.x,
                                layoutParams.y
                            )
                        }
                        return true
                    }
                }
                return false
            }
        })

        windowManager.addView(floatingView, layoutParams)
        setDotColor(COLOR_AMBER)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupHiddenWebView() {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(hiddenWebView, true)
            flush()
        }

        hiddenWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = false
            blockNetworkImage = true
        }

        hiddenWebView.webViewClient = object : WebViewClient() {
            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                val now = System.currentTimeMillis()
                if (now - lastAuthRequestMs < 4000L) {
                    consecutiveAuthCount++
                } else {
                    consecutiveAuthCount = 0
                }
                lastAuthRequestMs = now

                val creds = TickerPrefs.getAuthCredentials(this@FloatingTickerService)
                if (creds != null && consecutiveAuthCount == 0) {
                    handler?.proceed(creds.first, creds.second)
                } else {
                    handler?.cancel()
                    setDotColor(COLOR_RED)
                    tvSubStatus.text = "Login needed • Tap ⤢"
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                pageReady = true
                consecutiveAuthCount = 0
                pollRates()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    setDotColor(COLOR_RED)
                    tvSubStatus.text = "Connection error"
                }
            }
        }

        hiddenWebView.onResume()
        hiddenWebView.resumeTimers()
        hiddenWebView.loadUrl(TickerPrefs.getUrl(this))
    }

    private fun pollRates() {
        if (!::hiddenWebView.isInitialized || !pageReady) return

        hiddenWebView.evaluateJavascript(RateScraper.EXTRACT_JS) { raw ->
            val rates = RateScraper.parseResult(raw)
            TickerState.updateRates(rates)

            val now = System.currentTimeMillis()
            if (rates.btcRate != null || rates.ethRate != null) {
                lastSuccessMs = now
                updateRateViews(rates)
                setDotColor(COLOR_GREEN)
                tvSubStatus.text = "per USDT • ${timeFormat.format(Date(now))}"
            } else if (rates.loginRequired) {
                setDotColor(COLOR_RED)
                tvSubStatus.text = "Login needed • Tap ⤢"
            } else if (now - lastSuccessMs > STALE_RELOAD_MS) {
                lastSuccessMs = now
                setDotColor(COLOR_AMBER)
                tvSubStatus.text = "Reconnecting..."
                hiddenWebView.reload()
            }
        }
    }

    private fun updateRateViews(rates: ScrapedRates) {
        rates.btcRate?.let { btcStr ->
            tvBtcPrice.text = btcStr
            val num = rates.btcNumeric
            updateTrend(tvBtcTrend, lastBtcNum, num)
            if (num != null) lastBtcNum = num
        }

        rates.ethRate?.let { ethStr ->
            tvEthPrice.text = ethStr
            val num = rates.ethNumeric
            updateTrend(tvEthTrend, lastEthNum, num)
            if (num != null) lastEthNum = num
        }
    }

    private fun updateTrend(trendView: TextView, previous: Double?, current: Double?) {
        if (previous == null || current == null || previous == current) return
        if (current > previous) {
            trendView.text = "▲"
            trendView.setTextColor(Color.parseColor("#22C55E"))
        } else {
            trendView.text = "▼"
            trendView.setTextColor(Color.parseColor("#EF4444"))
        }
    }

    private fun setDotColor(colorHex: Int) {
        val bg = statusDot.background
        if (bg is GradientDrawable) {
            bg.setColor(colorHex)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        TickerState.updateRunning(false)
        if (::floatingView.isInitialized) {
            try {
                windowManager.removeView(floatingView)
            } catch (_: Exception) {
            }
        }
        if (::hiddenWebView.isInitialized) {
            hiddenWebView.stopLoading()
            hiddenWebView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.emlanis.floatingticker.STOP"
        const val ACTION_RELOAD_URL = "com.emlanis.floatingticker.RELOAD_URL"

        private const val CHANNEL_ID = "emlanis_floating_ticker_channel"
        private const val NOTIFICATION_ID = 1042
        private const val POLL_INTERVAL_MS = 2000L
        private const val STALE_RELOAD_MS = 45_000L

        private val COLOR_GREEN = Color.parseColor("#22C55E")
        private val COLOR_AMBER = Color.parseColor("#F59E0B")
        private val COLOR_RED = Color.parseColor("#EF4444")
    }
}
