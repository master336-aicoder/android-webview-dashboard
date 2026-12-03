package com.webview.loader

import android.content.Context

/**
 * 配置持久化（FR-7）。所有 getter 读取 SharedPreferences，setter 写入并递增 version，
 * MainActivity 在 onResume 时比对 version 决定是否应用配置与重载页面。
 */
class ConfigStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("webview_cfg", Context.MODE_PRIVATE)

    /** 配置版本号，任何影响渲染的配置变更后 +1 */
    val version: Int get() = sp.getInt(KEY_VERSION, 0)

    private fun bump(reload: Boolean) {
        sp.edit()
            .putInt(KEY_VERSION, version + 1)
            .putBoolean(KEY_RELOAD, sp.getBoolean(KEY_RELOAD, false) || reload)
            .apply()
    }

    var url: String
        get() = sp.getString(KEY_URL, "") ?: ""
        set(v) { sp.edit().putString(KEY_URL, v).apply() }

    var refreshOn: Boolean
        get() = sp.getBoolean(KEY_REFRESH_ON, false)
        set(v) { sp.edit().putBoolean(KEY_REFRESH_ON, v).apply(); bump(false) }

    var refreshSec: Int
        get() = sp.getInt(KEY_REFRESH_SEC, 60)
        set(v) { sp.edit().putInt(KEY_REFRESH_SEC, v).apply(); bump(false) }

    var jsOn: Boolean
        get() = sp.getBoolean(KEY_JS_ON, true)
        set(v) { sp.edit().putBoolean(KEY_JS_ON, v).apply(); bump(true) }

    /** 0~3 预置 UA，4 自定义（见 [UA]） */
    var uaMode: Int
        get() = sp.getInt(KEY_UA_MODE, 0)
        set(v) { sp.edit().putInt(KEY_UA_MODE, v).apply(); bump(true) }

    var uaCustom: String
        get() = sp.getString(KEY_UA_CUSTOM, "") ?: ""
        set(v) { sp.edit().putString(KEY_UA_CUSTOM, v).apply(); bump(true) }

    var resW: Int
        get() = sp.getInt(KEY_RES_W, 390)
        set(v) { sp.edit().putInt(KEY_RES_W, v).apply(); bump(true) }

    var resH: Int
        get() = sp.getInt(KEY_RES_H, 844)
        set(v) { sp.edit().putInt(KEY_RES_H, v).apply(); bump(true) }

    fun setRes(w: Int, h: Int) {
        sp.edit().putInt(KEY_RES_W, w).putInt(KEY_RES_H, h).apply()
        bump(true)
    }

    /** 0×0 为"全屏"档位：按设备实际尺寸渲染，不做分辨率模拟与缩放 */
    val isFullscreen: Boolean
        get() = resW == 0 || resH == 0

    /** true 缩放适配，false 原始大小 */
    var fitMode: Boolean
        get() = sp.getBoolean(KEY_FIT, true)
        set(v) { sp.edit().putBoolean(KEY_FIT, v).apply(); bump(true) }

    /** 屏幕方向：0 跟随系统，1 竖屏，2 横屏 */
    var orientationMode: Int
        get() = sp.getInt(KEY_ORIENT, 0)
        set(v) { sp.edit().putInt(KEY_ORIENT, v).apply(); bump(false) }

    /** 页面整体缩放百分比（FR-10），25~400，默认 100 */
    var pageZoom: Int
        get() = sp.getInt(KEY_PAGE_ZOOM, 100)
        set(v) { sp.edit().putInt(KEY_PAGE_ZOOM, v).apply(); bump(false) }

    /** 基准字号 px（FR-11），html 根元素 font-size，4~72，默认 4 */
    var baseFontPx: Int
        get() = sp.getInt(KEY_BASE_FONT, 4)
        set(v) { sp.edit().putInt(KEY_BASE_FONT, v).apply(); bump(false) }

    /** 文字缩放百分比（FR-11），作用于 WebSettings.textZoom，25~400，默认 100 */
    var textZoom: Int
        get() = sp.getInt(KEY_TEXT_ZOOM, 100)
        set(v) { sp.edit().putInt(KEY_TEXT_ZOOM, v).apply(); bump(true) }

    var debugOn: Boolean
        get() = sp.getBoolean(KEY_DEBUG, false)
        set(v) { sp.edit().putBoolean(KEY_DEBUG, v).apply(); bump(false) }

    /** 当前生效的 UA 字符串 */
    fun uaString(): String = UA.uaString(uaMode, uaCustom)

    fun markLoad() { sp.edit().putBoolean(KEY_LOAD, true).apply() }
    fun consumeLoad(): Boolean = consumeBoolean(KEY_LOAD)

    fun markStop() { sp.edit().putBoolean(KEY_STOP, true).apply() }
    fun consumeStop(): Boolean = consumeBoolean(KEY_STOP)

    fun markNav(dir: Int) { sp.edit().putInt(KEY_NAV, dir).apply() }
    fun consumeNav(): Int {
        val v = sp.getInt(KEY_NAV, 0)
        if (v != 0) sp.edit().putInt(KEY_NAV, 0).apply()
        return v
    }

    /** 消费"需要重载页面"标记，由 MainActivity 在应用配置后调用 */
    fun consumeReload(): Boolean = consumeBoolean(KEY_RELOAD)

    /** 恢复默认配置，仅保留 URL */
    fun resetAll() {
        val keepUrl = url
        sp.edit().clear().putString(KEY_URL, keepUrl).apply()
    }

    private fun consumeBoolean(key: String): Boolean {
        val v = sp.getBoolean(key, false)
        if (v) sp.edit().putBoolean(key, false).apply()
        return v
    }

    private companion object {
        const val KEY_VERSION = "version"
        const val KEY_URL = "url"
        const val KEY_REFRESH_ON = "refresh_on"
        const val KEY_REFRESH_SEC = "refresh_sec"
        const val KEY_JS_ON = "js_on"
        const val KEY_UA_MODE = "ua_mode"
        const val KEY_UA_CUSTOM = "ua_custom"
        const val KEY_RES_W = "res_w"
        const val KEY_RES_H = "res_h"
        const val KEY_FIT = "fit_mode"
        const val KEY_ORIENT = "orientation_mode"
        const val KEY_PAGE_ZOOM = "page_zoom"
        const val KEY_BASE_FONT = "base_font_px"
        const val KEY_TEXT_ZOOM = "text_zoom"
        const val KEY_DEBUG = "debug_on"
        const val KEY_LOAD = "load_flag"
        const val KEY_STOP = "stop_flag"
        const val KEY_NAV = "nav_flag"
        const val KEY_RELOAD = "reload_flag"
    }
}

/** UA 预置（FR-5），取值与主流浏览器公开 UA 格式一致 */
object UA {
    const val MODE_MOBILE = 0
    const val MODE_IOS = 1
    const val MODE_DESKTOP = 2
    const val MODE_MAC = 3
    const val MODE_CUSTOM = 4

    val PRESETS = listOf(
        "移动端 Chrome（Android）" to
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        "iOS Safari" to
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
        "桌面端 Chrome（Windows）" to
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "桌面端 Safari（macOS）" to
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"
    )

    fun uaString(mode: Int, custom: String): String =
        if (mode in 0 until PRESETS.size) PRESETS[mode].second
        else custom.ifEmpty { PRESETS[MODE_MOBILE].second }
}

/** 分辨率预置档位（FR-6），逻辑像素 W×H；0×0 为"全屏"，手机与电脑列表均含 */
object Presets {
    val PC = listOf(
        1280 to 720, 1366 to 768, 1440 to 900,
        1600 to 900, 1920 to 1080, 2560 to 1440,
        0 to 0
    )
    val PHONE = listOf(
        360 to 640, 360 to 800, 375 to 667,
        390 to 844, 412 to 915, 414 to 896,
        0 to 0
    )
}
