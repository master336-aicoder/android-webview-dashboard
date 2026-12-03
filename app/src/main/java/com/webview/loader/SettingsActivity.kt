package com.webview.loader

import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 设置页（FR-7）：集中承载 URL、自动刷新、JS、UA、分辨率全部配置。
 * 修改即时保存生效，返回（系统返回键或返回按钮）回到全屏主界面。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var cfg: ConfigStore
    private lateinit var urlInput: EditText
    private lateinit var urlError: TextView
    private lateinit var etInterval: EditText
    private lateinit var etUaCustom: EditText
    private lateinit var etWidth: EditText
    private lateinit var etHeight: EditText
    private lateinit var etPageZoom: EditText
    private lateinit var etTextZoom: EditText
    private lateinit var etBaseFont: EditText
    private val resButtons = mutableListOf<Pair<Pair<Int, Int>, Button>>()
    private val zoomButtons = mutableListOf<Pair<Int, Button>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = ConfigStore(this)
        setContentView(R.layout.activity_settings)

        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }

        setupUrlSection()
        setupRefreshSection()
        setupJsSection()
        setupUaSection()
        setupResolutionSection()
        setupDisplaySection()
        setupZoomSection()
        setupOrientationSection()
        setupDebugSection()

        findViewById<Button>(R.id.btnReset).setOnClickListener {
            cfg.resetAll()
            Toast.makeText(this, "已恢复默认配置", Toast.LENGTH_SHORT).show()
            recreate()
        }
    }

    private fun setupUrlSection() {
        urlInput = findViewById(R.id.urlInput)
        urlError = findViewById(R.id.urlError)
        urlInput.setText(cfg.url)

        findViewById<Button>(R.id.btnLoad).setOnClickListener {
            val normalized = normalizeUrl(urlInput.text.toString())
            if (normalized == null) {
                urlError.text = "请输入合法的网址或域名"
                urlError.visibility = android.view.View.VISIBLE
            } else {
                urlError.visibility = android.view.View.GONE
                cfg.url = normalized
                cfg.markLoad()
                finish()
            }
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener { cfg.markStop() }
        findViewById<Button>(R.id.btnGoBack).setOnClickListener { cfg.markNav(-1) }
        findViewById<Button>(R.id.btnGoForward).setOnClickListener { cfg.markNav(1) }
    }

    /** 无协议前缀时补全 https://，非法输入返回 null（FR-1 校验规则） */
    private fun normalizeUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty() || t.length > 2048 || t.any { it.isWhitespace() }) return null
        if (t.startsWith("http://") || t.startsWith("https://")) return t
        val domainLike = Regex("^[A-Za-z0-9.-]+(:\\d+)?(/[\\w./?%&=+#~-]*)?$").matches(t)
        return if (domainLike && t.contains('.')) "https://$t" else null
    }

    private fun setupRefreshSection() {
        val sw = findViewById<Switch>(R.id.swRefresh)
        etInterval = findViewById(R.id.etInterval)
        sw.isChecked = cfg.refreshOn
        etInterval.setText(cfg.refreshSec.toString())
        sw.setOnCheckedChangeListener { _, checked -> cfg.refreshOn = checked }
        etInterval.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val v = s?.toString()?.toIntOrNull()
                if (v == null || v < 5 || v > 86400) {
                    if (v != null) {
                        Toast.makeText(this@SettingsActivity, "间隔需在 5~86400 秒之间", Toast.LENGTH_SHORT).show()
                        etInterval.setText(cfg.refreshSec.toString())
                    }
                } else if (v != cfg.refreshSec) {
                    cfg.refreshSec = v
                }
            }
        })
    }

    private fun setupJsSection() {
        val sw = findViewById<Switch>(R.id.swJs)
        sw.isChecked = cfg.jsOn
        sw.setOnCheckedChangeListener { _, checked ->
            cfg.jsOn = checked
            Toast.makeText(
                this,
                if (checked) "已启用 JS，返回后重载生效" else "已禁用 JS，返回后重载生效",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setupUaSection() {
        val rg = findViewById<RadioGroup>(R.id.rgUa)
        etUaCustom = findViewById(R.id.etUaCustom)
        val radios = listOf(
            findViewById<RadioButton>(R.id.rbUaMobile),
            findViewById<RadioButton>(R.id.rbUaIos),
            findViewById<RadioButton>(R.id.rbUaDesktop),
            findViewById<RadioButton>(R.id.rbUaMac),
            findViewById<RadioButton>(R.id.rbUaCustom)
        )
        radios[cfg.uaMode.coerceIn(0, 4)].isChecked = true
        etUaCustom.setText(cfg.uaCustom)
        etUaCustom.visibility =
            if (cfg.uaMode == UA.MODE_CUSTOM) android.view.View.VISIBLE else android.view.View.GONE

        rg.setOnCheckedChangeListener { _, checkedId ->
            val mode = radios.indexOfFirst { it.id == checkedId }
            if (mode >= 0) {
                if (mode == UA.MODE_CUSTOM) {
                    val custom = etUaCustom.text.toString().trim()
                    if (custom.isEmpty() || custom.any { it == '<' || it == '>' || it == '\n' }) {
                        etUaCustom.error = "自定义 UA 需为 1~256 字符，且不含换行与尖括号"
                        return@setOnCheckedChangeListener
                    }
                    cfg.uaCustom = custom
                }
                cfg.uaMode = mode
                etUaCustom.visibility =
                    if (mode == UA.MODE_CUSTOM) android.view.View.VISIBLE else android.view.View.GONE
                Toast.makeText(this, "视图已切换：${UA.PRESETS.getOrNull(mode)?.first ?: "自定义"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupResolutionSection() {
        buildResGrid(findViewById(R.id.gridPc), Presets.PC)
        buildResGrid(findViewById(R.id.gridPhone), Presets.PHONE)
        etWidth = findViewById(R.id.etWidth)
        etHeight = findViewById(R.id.etHeight)
        etWidth.setText(cfg.resW.toString())
        etHeight.setText(cfg.resH.toString())
        refreshResHighlight()

        findViewById<Button>(R.id.btnApplyRes).setOnClickListener {
            val w = etWidth.text.toString().toIntOrNull()
            val h = etHeight.text.toString().toIntOrNull()
            if (w == null || w < 320 || w > 3840) {
                Toast.makeText(this, "宽度需在 320~3840 之间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (h == null || h < 480 || h > 2160) {
                Toast.makeText(this, "高度需在 480~2160 之间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            cfg.setRes(w, h)
            refreshResHighlight()
            Toast.makeText(this, "已应用分辨率 ${w}×${h}，返回后生效", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildResGrid(grid: GridLayout, presets: List<Pair<Int, Int>>) {
        presets.forEach { size ->
            val label = if (size.first == 0) "全屏" else "${size.first}×${size.second}"
            val btn = Button(this).apply {
                text = label
                textSize = 12f
                minWidth = 0
                setMinWidth(0)
                setPadding(8, 4, 8, 4)
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(4, 4, 4, 4)
                }
                layoutParams = lp
                setOnClickListener {
                    cfg.setRes(size.first, size.second)
                    if (size.first != 0) {
                        etWidth.setText(size.first.toString())
                        etHeight.setText(size.second.toString())
                    }
                    refreshResHighlight()
                    Toast.makeText(
                        this@SettingsActivity,
                        if (size.first == 0) "已应用全屏（按设备实际尺寸渲染），返回后生效"
                        else "已应用分辨率 ${size.first}×${size.second}，返回后生效",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            resButtons.add(size to btn)
            grid.addView(btn)
        }
    }

    private fun refreshResHighlight() {
        resButtons.forEach { (size, btn) ->
            val selected = size.first == cfg.resW && size.second == cfg.resH
            btn.setBackgroundColor(if (selected) Color.parseColor("#2E7D32") else Color.parseColor("#E0E0E0"))
            btn.setTextColor(if (selected) Color.WHITE else Color.DKGRAY)
        }
    }

    private fun setupDisplaySection() {
        val rg = findViewById<RadioGroup>(R.id.rgDisplay)
        findViewById<RadioButton>(if (cfg.fitMode) R.id.rbFit else R.id.rbRaw).isChecked = true
        rg.setOnCheckedChangeListener { _, checkedId ->
            cfg.fitMode = checkedId == R.id.rbFit
            Toast.makeText(
                this,
                if (cfg.fitMode) "显示方式：缩放适配" else "显示方式：原始大小",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setupZoomSection() {
        val row = findViewById<LinearLayout>(R.id.rowZoomPresets)
        listOf(60, 80, 100, 120).forEach { pct ->
            val btn = Button(this).apply {
                text = "$pct%"
                textSize = 12f
                minWidth = 0
                setMinWidth(0)
                setPadding(8, 4, 8, 4)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { setMargins(4, 0, 4, 0) }
                setOnClickListener {
                    cfg.pageZoom = pct
                    etPageZoom.setText(pct.toString())
                    refreshZoomHighlight()
                    Toast.makeText(
                        this@SettingsActivity,
                        "已应用页面缩放 $pct%，返回后生效",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            zoomButtons.add(pct to btn)
            row.addView(btn)
        }
        etPageZoom = findViewById(R.id.etPageZoom)
        etTextZoom = findViewById(R.id.etTextZoom)
        etBaseFont = findViewById(R.id.etBaseFont)
        etPageZoom.setText(cfg.pageZoom.toString())
        etTextZoom.setText(cfg.textZoom.toString())
        etBaseFont.setText(cfg.baseFontPx.toString())
        refreshZoomHighlight()

        findViewById<Button>(R.id.btnApplyPageZoom).setOnClickListener {
            val v = etPageZoom.text.toString().toIntOrNull()
            if (v == null || v < 25 || v > 400) {
                Toast.makeText(this, "页面缩放需在 25~400% 之间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            cfg.pageZoom = v
            refreshZoomHighlight()
            Toast.makeText(this, "已应用页面缩放 $v%，返回后生效", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnApplyTextZoom).setOnClickListener {
            val v = etTextZoom.text.toString().toIntOrNull()
            if (v == null || v < 25 || v > 400) {
                Toast.makeText(this, "文字缩放需在 25~400% 之间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            cfg.textZoom = v
            Toast.makeText(this, "已应用文字缩放 $v%，返回后重载生效", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnApplyBaseFont).setOnClickListener {
            val v = etBaseFont.text.toString().toIntOrNull()
            if (v == null || v < 4 || v > 72) {
                Toast.makeText(this, "基准字号需在 4~72 px 之间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            cfg.baseFontPx = v
            Toast.makeText(this, "已应用基准字号 ${v}px，返回后生效", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshZoomHighlight() {
        zoomButtons.forEach { (pct, btn) ->
            val selected = pct == cfg.pageZoom
            btn.setBackgroundColor(if (selected) Color.parseColor("#2E7D32") else Color.parseColor("#E0E0E0"))
            btn.setTextColor(if (selected) Color.WHITE else Color.DKGRAY)
        }
    }

    private fun setupOrientationSection() {
        val rg = findViewById<RadioGroup>(R.id.rgOrientation)
        val radios = listOf(
            findViewById<RadioButton>(R.id.rbOrientAuto),
            findViewById<RadioButton>(R.id.rbOrientPortrait),
            findViewById<RadioButton>(R.id.rbOrientLandscape)
        )
        radios[cfg.orientationMode.coerceIn(0, 2)].isChecked = true
        rg.setOnCheckedChangeListener { _, checkedId ->
            val mode = radios.indexOfFirst { it.id == checkedId }
            if (mode >= 0) {
                cfg.orientationMode = mode
                Toast.makeText(
                    this,
                    "返回后切换为" + listOf("跟随系统", "竖屏", "横屏")[mode],
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun setupDebugSection() {
        val sw = findViewById<Switch>(R.id.swDebug)
        sw.isChecked = cfg.debugOn
        sw.setOnCheckedChangeListener { _, checked -> cfg.debugOn = checked }
    }
}
