package com.emlanis.floatingticker

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var mainWebView: WebView
    private lateinit var tvDetectedRates: TextView
    private lateinit var btnToggleFloating: Button
    private lateinit var btnReloadPage: Button
    private lateinit var btnChangeUrl: Button

    private val handler = Handler(Looper.getMainLooper())
    private var startAfterPermission = false

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            if (startAfterPermission) {
                startAfterPermission = false
                startFloatingServiceWithNotifCheck()
            }
        } else {
            startAfterPermission = false
            Toast.makeText(
                this,
                "Ka kunna izinin 'Appear on top' domin floating window ya yi aiki.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        launchFloatingService()
    }

    private val stateListener: (Boolean, ScrapedRates?) -> Unit = { running, rates ->
        runOnUiThread {
            updateToggleButton(running)
            if (rates != null && (rates.btcRate != null || rates.ethRate != null)) {
                updateRateSummary(rates)
            }
        }
    }

    private val previewPollRunnable = object : Runnable {
        override fun run() {
            if (::mainWebView.isInitialized) {
                mainWebView.evaluateJavascript(RateScraper.EXTRACT_JS) { raw ->
                    val rates = RateScraper.parseResult(raw)
                    if (rates.btcRate != null || rates.ethRate != null) {
                        updateRateSummary(rates)
                    }
                }
            }
            handler.postDelayed(this, 2500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        mainWebView = findViewById(R.id.mainWebView)
        tvDetectedRates = findViewById(R.id.tvDetectedRates)
        btnToggleFloating = findViewById(R.id.btnToggleFloating)
        btnReloadPage = findViewById(R.id.btnReloadPage)
        btnChangeUrl = findViewById(R.id.btnChangeUrl)

        setupWebView()
        setupButtons()
        setupBackNavigation()
    }

    override fun onStart() {
        super.onStart()
        TickerState.addListener(stateListener)
        handler.postDelayed(previewPollRunnable, 1500L)
    }

    override fun onStop() {
        handler.removeCallbacks(previewPollRunnable)
        TickerState.removeListener(stateListener)
        CookieManager.getInstance().flush()
        super.onStop()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(mainWebView, true)
        }

        mainWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
        }

        mainWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                CookieManager.getInstance().flush()
            }
        }

        mainWebView.loadUrl(TickerPrefs.getUrl(this))
    }

    private fun setupButtons() {
        btnToggleFloating.setOnClickListener {
            if (TickerState.isRunning) {
                stopService(Intent(this, FloatingTickerService::class.java))
            } else {
                requestStartFloating()
            }
        }

        btnReloadPage.setOnClickListener {
            mainWebView.reload()
        }

        btnChangeUrl.setOnClickListener {
            showUrlDialog()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (mainWebView.canGoBack()) {
                    mainWebView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun requestStartFloating() {
        CookieManager.getInstance().flush()
        if (!Settings.canDrawOverlays(this)) {
            startAfterPermission = true
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
            return
        }
        startFloatingServiceWithNotifCheck()
    }

    private fun startFloatingServiceWithNotifCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        launchFloatingService()
    }

    private fun launchFloatingService() {
        val intent = Intent(this, FloatingTickerService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun updateToggleButton(running: Boolean) {
        if (running) {
            btnToggleFloating.text = "Stop Floating Window"
            btnToggleFloating.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EF4444"))
            btnToggleFloating.setTextColor(Color.WHITE)
        } else {
            btnToggleFloating.text = "Start Floating Window"
            btnToggleFloating.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F0B90B"))
            btnToggleFloating.setTextColor(Color.parseColor("#111827"))
        }
    }

    private fun updateRateSummary(rates: ScrapedRates) {
        val btc = rates.btcRate ?: "---"
        val eth = rates.ethRate ?: "---"
        tvDetectedRates.text = "BTC: $btc   |   ETH: $eth"
    }

    private fun showUrlDialog() {
        val input = EditText(this).apply {
            setText(TickerPrefs.getUrl(this@MainActivity))
            setSelection(text.length)
        }

        AlertDialog.Builder(this)
            .setTitle("Dashboard URL")
            .setMessage("Shigar da adireshin dashboard ɗin:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newUrl = input.text.toString().trim()
                if (newUrl.isNotEmpty()) {
                    TickerPrefs.setUrl(this, newUrl)
                    mainWebView.loadUrl(TickerPrefs.getUrl(this))
                    if (TickerState.isRunning) {
                        val reloadIntent = Intent(this, FloatingTickerService::class.java).apply {
                            action = FloatingTickerService.ACTION_RELOAD_URL
                        }
                        startService(reloadIntent)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        mainWebView.destroy()
        super.onDestroy()
    }
}
