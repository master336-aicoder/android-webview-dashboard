package com.webview.loader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.hypot

/**
 * 全屏 WebView 主界面。
 * 无常驻工具栏；点击页面空白处（elementFromPoint 判定非交互元素）进入设置页，
 * 长按 500ms 为备用入口。自动刷新以右上角半透明徽标显示倒计时。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var cfg: ConfigStore
    private lateinit var container: FrameLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var badge: TextView
    private lateinit var errorPanel: LinearLayout
    private lateinit var errorText: TextView

    private var webView: WebView? = null
    private var appliedVersion = -1
    private var density = 1f

    // 触摸跟踪：判定"单次轻触空白处"
    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var multiTouch = false
    private lateinit var gestureDetector: GestureDetector

    // 自动刷新计时
    private val handler = Handler(Looper.getMainLooper())
    private var refreshDeadline = 0L
    private var timerPaused = false
    private var pausedRemain = 0L
    private var pageLoading = false

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (cfg.refreshOn && !timerPaused) {
                badge.visibility = View.VISIBLE
                val remain = ((refreshDeadline - now) / 1000L).coerceAtLeast(0)
                badge.text = "${remain}s 后刷新"
                if (now >= refreshDeadline) {
                    val w = webView
                    if (w != null && pageLoading) {
                        // 页面加载中则顺延一个间隔（FR-3 边界规则）
                        refreshDeadline = now + cfg.refreshSec * 1000L
                    } else {
                        resetTimer()
                        w?.reload()
                    }
                }
            } else {
                badge.visibility = View.GONE
            }
            handler.postDelayed(this, 500)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    pausedRemain = (refreshDeadline - System.currentTimeMillis()).coerceAtLeast(0)
                    timerPaused = true
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (timerPaused) {
                        // 从暂停点恢复，不立即触发刷新（AC-5）
                        refreshDeadline = System.currentTimeMillis() + pausedRemain.coerceAtLeast(1000L)
                        timerPaused = false
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = ConfigStore(this)
        density = resources.displayMetrics.density
        setContentView(R.layout.activity_main)

        container = findViewById(R.id.viewportContainer)
        // 旋转等导致的容器尺寸变化须重新排版视口（configChanges 下 Activity 不重建）
        container.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or2, ob ->
            if ((r - l) != (or2 - ol) || (b - t) != (ob - ot)) {
                container.post { rebuildViewport() }
            }
        }
        progressBar = findViewById(R.id.progressBar)
        badge = findViewById(R.id.badge)
        errorPanel = findViewById(R.id.errorPanel)
        errorText = findViewById(R.id.errorText)
        findViewById<Button>(R.id.retryBtn).setOnClickListener {
            hideError()
            webView?.reload()
        }
        badge.setOnClickListener { openSettings() }

        enterImmersive()

        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                openSettings()
            }
        })

        createWebView()
        applyOrientation()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = webView
                if (w != null && w.canGoBack()) w.goBack() else finish()
            }
        })

        // 等待容器完成测量后再排版视口
        container.post {
            rebuildViewport()
            if (cfg.url.isNotEmpty()) {
                webView?.loadUrl(cfg.url)
            } else {
                openSettings()
            }
            resetTimer()
        }
    }

    private fun createWebView() {
        val w = WebView(this)
        webView = w
        w.settings.apply {
            javaScriptEnabled = cfg.jsOn
            userAgentString = cfg.uaString()
            useWideViewPort = true
            loadWithOverviewMode = cfg.fitMode
            domStorageEnabled = true
            allowFileAccess = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        WebView.setWebContentsDebuggingEnabled(cfg.debugOn)
        // 长按作为设置备用入口，禁用 WebView 自身长按选择
        w.isLongClickable = false
        w.setBackgroundColor(Color.WHITE)
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                pageLoading = true
                hideError()
                progressBar.visibility = View.VISIBLE
                progressBar.progress = 0
            }

            override fun onPageFinished(view: WebView, url: String) {
                pageLoading = false
                progressBar.progress = 100
                handler.postDelayed({ progressBar.visibility = View.GONE }, 800)
                applyPageStyle()
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    pageLoading = false
                    showError("加载失败（错误码 ${error.errorCode}）：${error.description}")
                }
            }

            override fun onReceivedSslError(
                view: WebView, sslHandler: SslErrorHandler, error: SslError
            ) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("证书校验失败")
                    .setMessage("该站点证书存在问题，可能存在安全风险。仍要继续访问吗？")
                    .setPositiveButton("继续访问") { d, _ -> sslHandler.proceed(); d.dismiss() }
                    .setNegativeButton("取消") { d, _ -> sslHandler.cancel(); d.dismiss() }
                    .show()
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (newProgress < 100 && errorPanel.visibility != View.VISIBLE) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                }
            }
        }
    }

    /** 应用影响渲染的配置项（JS/UA/文字缩放/方向/调试），在版本变更时调用 */
    private fun applySettings() {
        val w = webView ?: return
        w.settings.javaScriptEnabled = cfg.jsOn
        w.settings.userAgentString = cfg.uaString()
        w.settings.textZoom = cfg.textZoom
        w.settings.loadWithOverviewMode = cfg.fitMode
        WebView.setWebContentsDebuggingEnabled(cfg.debugOn)
        applyOrientation()
    }

    private fun applyOrientation() {
        requestedOrientation = when (cfg.orientationMode) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /**
     * 页面缩放与基准字号（FR-10/FR-11）：注入 CSS zoom 实现整页缩放，
     * html 根元素 font-size 强制为基准字号（影响 rem 布局）。
     * 依赖 JS，禁用时不生效；页面加载完成后自动重新应用。
     */
    private fun applyPageStyle() {
        val w = webView ?: return
        if (!cfg.jsOn) return
        val zoom = cfg.pageZoom / 100.0
        val base = cfg.baseFontPx
        val js = "(function(){var de=document.documentElement;if(!de)return;" +
            "de.style.zoom='$zoom';" +
            "de.style.setProperty('font-size','$base" + "px','important');})()"
        w.evaluateJavascript(js, null)
    }

    /**
     * 分辨率模拟排版（FR-6）：WebView 以 resW×resH 逻辑像素 × 屏幕密度 布局
     * （Chromium 按显示密度换算 CSS 像素，视口精确等于所选分辨率），
     * 缩放适配模式整体等比缩放到屏幕宽度，原始大小模式允许横向滚动。
     */
    private fun rebuildViewport() {
        val w = webView ?: return
        (w.parent as? ViewGroup)?.removeView(w)
        container.removeAllViews()
        val screenW = container.width
        val screenH = container.height
        if (screenW == 0 || screenH == 0) {
            container.post { rebuildViewport() }
            return
        }
        val vw = (cfg.resW * density).toInt().coerceAtLeast(1)
        val vh = (cfg.resH * density).toInt().coerceAtLeast(1)
        if (cfg.isFullscreen) {
            // 全屏档：WebView 直接铺满容器，不缩放
            w.scaleX = 1f
            w.scaleY = 1f
            w.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            container.addView(w)
            return
        }
        w.layoutParams = FrameLayout.LayoutParams(vw, vh)
        if (cfg.fitMode) {
            // 宽高双向适配：完整视口可见，横屏下不会因仅适配宽度而放大裁切
            val scale = minOf(screenW.toFloat() / vw, screenH.toFloat() / vh)
            val drawnW = (vw * scale).toInt()
            val drawnH = (vh * scale).toInt()
            val wrapper = FrameLayout(this)
            wrapper.layoutParams = FrameLayout.LayoutParams(drawnW, drawnH)
            wrapper.addView(w)
            w.pivotX = 0f
            w.pivotY = 0f
            w.scaleX = scale
            w.scaleY = scale
            container.addView(
                wrapper,
                FrameLayout.LayoutParams(drawnW, drawnH, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            )
        } else {
            val hsv = HorizontalScrollView(this)
            hsv.addView(w)
            container.addView(
                hsv,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, vh.coerceAtMost(screenH))
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val versionChanged = cfg.version != appliedVersion
        if (versionChanged) {
            appliedVersion = cfg.version
            applySettings()
            rebuildViewport()
            applyPageStyle()
        }
        // 动作标记独立于版本消费，避免 URL 加载/停止/导航丢失
        val needReload = cfg.consumeReload()
        if (cfg.consumeLoad()) {
            if (cfg.url.isNotEmpty()) webView?.loadUrl(cfg.url)
            resetTimer()
        } else if (versionChanged && needReload) {
            webView?.reload()
            resetTimer()
        }
        if (cfg.consumeStop()) webView?.stopLoading()
        when (cfg.consumeNav()) {
            -1 -> webView?.goBack()
            1 -> webView?.goForward()
        }
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: IllegalArgumentException) {
        }
        handler.removeCallbacksAndMessages(null)
        // 释放 WebView，避免定时器与内核资源泄漏
        webView?.apply {
            (parent as? ViewGroup)?.removeView(this)
            stopLoading()
            destroy()
        }
        webView = null
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downTime = SystemClock.uptimeMillis()
                downX = ev.x
                downY = ev.y
                multiTouch = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            MotionEvent.ACTION_UP -> {
                val duration = SystemClock.uptimeMillis() - downTime
                val distance = hypot((ev.x - downX).toDouble(), (ev.y - downY).toDouble())
                // 单次轻触且位移小才进入空白判定，滚动/缩放/双击不触发
                if (!multiTouch && duration < 300 && distance < 30 * density) {
                    maybeBlankTap(ev.x, ev.y)
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 触点换算为视口归一化坐标，注入 JS 判定是否命中空白区域（FR-7 入口） */
    private fun maybeBlankTap(x: Float, y: Float) {
        val w = webView ?: return
        // JS 禁用时 elementFromPoint 不可用，轻触直接视为命中空白
        if (!cfg.jsOn) {
            openSettings()
            return
        }
        val loc = IntArray(2)
        w.getLocationOnScreen(loc)
        if (w.width == 0 || w.height == 0) return
        // 触点换算须基于缩放后的实际绘制尺寸，而非布局尺寸
        val drawnW = w.width * w.scaleX
        val drawnH = w.height * w.scaleY
        val nx = (x - loc[0]) / drawnW
        val ny = (y - loc[1]) / drawnH
        if (nx < 0 || nx > 1 || ny < 0 || ny > 1) return
        val js = "(function(nx,ny){" +
            "var x=nx*window.innerWidth,y=ny*window.innerHeight;" +
            "var el=document.elementFromPoint(x,y);" +
            "if(!el)return 'blank';" +
            "var t=el.tagName;" +
            "if(t==='HTML'||t==='BODY')return 'blank';" +
            "if(el.closest('a,button,input,select,textarea,[onclick],[role=\"button\"],[contenteditable]'))return 'interactive';" +
            "return 'blank';" +
            "})($nx,$ny)"
        w.evaluateJavascript(js) { result ->
            if (result?.trim('"') == "blank") openSettings()
        }
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun resetTimer() {
        refreshDeadline = System.currentTimeMillis() + cfg.refreshSec * 1000L
        timerPaused = false
    }

    private fun showError(msg: String) {
        errorText.text = msg
        errorPanel.visibility = View.VISIBLE
        progressBar.visibility = View.GONE
    }

    private fun hideError() {
        errorPanel.visibility = View.GONE
    }

    /** 全屏沉浸：隐藏状态栏与导航栏，侧边滑动临时显示 */
    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
