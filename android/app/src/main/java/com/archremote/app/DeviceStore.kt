package com.archremote.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ThemeMode(val label: String) {
    SYSTEM("Системная"),
    DARK("Тёмная"),
    LIGHT("Светлая"),
}

enum class ThemePalette(val label: String, val previewColor: Long) {
    SYSTEM("Системная", 0xFF67D1FF),
    CYAN("Неон", 0xFF38BDF8),
    VIOLET("Аметист", 0xFFC084FC),
    EMERALD("Изумруд", 0xFF34D399),
    AMBER("Закат", 0xFFFB923C),
    CRIMSON("Рубин", 0xFFF87171),
    SAKURA("Сакура", 0xFFF472B6),
    OCEAN("Океан", 0xFF60A5FA),
    TOKYO("Токио", 0xFF7AA2F7),
    GRUVBOX("Грувбокс", 0xFFFABD2F),
    MONOCHROME("Монохром", 0xFFE5E7EB),
}

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: ThemePalette = ThemePalette.SYSTEM,
)

enum class MiniPadSize(val label: String, val heightDp: Int) {
    COMPACT("Малый", 110),
    MEDIUM("Средний", 148),
    LARGE("Большой", 190),
}

enum class SurfaceStyle(val label: String) {
    SOLID("Обычный"),
    FROSTED("Frosted Glass"),
}

data class AppSettings(
    val theme: ThemeSettings = ThemeSettings(),
    val surfaceStyle: SurfaceStyle = SurfaceStyle.FROSTED,
    val defaultSensitivity: Float = 1.5f,
    val naturalScroll: Boolean = false,
    val hapticFeedback: Boolean = true,
    val miniPadSize: MiniPadSize = MiniPadSize.MEDIUM,
    val keepScreenOn: Boolean = true,
    val showStreamHud: Boolean = true,
    val bypassVpnForLan: Boolean = true,
    val pollIntervalSec: Int = 5,
    val terminalFontSize: Int = 13,
)

data class DeviceProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Мой ПК",
    val lanUrl: String = "",
    val wanUrl: String = "",
    val useWan: Boolean = false,
    val macAddress: String = "",
    val wolHost: String = "255.255.255.255",
    val wolPort: Int = 9,
    val allowSelfSigned: Boolean = true,
    val token: String = "",
) {
    fun activeUrl(): String {
        val preferred = if (useWan) wanUrl else lanUrl
        val fallback = if (useWan) lanUrl else wanUrl
        val raw = preferred.ifBlank { fallback }.trim().trimEnd('/')
        if (raw.isEmpty()) return ""
        return if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
    }

    fun activeRouteLabel(): String = when {
        useWan && wanUrl.isNotBlank() -> "WAN"
        !useWan && lanUrl.isNotBlank() -> "LAN"
        wanUrl.isNotBlank() -> "WAN"
        else -> "LAN"
    }
}

class DeviceStore(context: Context) {
    private val prefs = context.getSharedPreferences("dem0nstration_prefs", Context.MODE_PRIVATE)

    fun loadDevices(): List<DeviceProfile> {
        val raw = prefs.getString("devices_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                DeviceProfile(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "ПК"),
                    lanUrl = o.optString("lanUrl", ""),
                    wanUrl = o.optString("wanUrl", ""),
                    useWan = o.optBoolean("useWan", false),
                    macAddress = o.optString("macAddress", ""),
                    wolHost = o.optString("wolHost", "255.255.255.255"),
                    wolPort = o.optInt("wolPort", 9),
                    allowSelfSigned = o.optBoolean("allowSelfSigned", true),
                    token = o.optString("token", ""),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveDevices(devices: List<DeviceProfile>) {
        val arr = JSONArray()
        devices.forEach { d ->
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("name", d.name)
                    .put("lanUrl", d.lanUrl)
                    .put("wanUrl", d.wanUrl)
                    .put("useWan", d.useWan)
                    .put("macAddress", d.macAddress)
                    .put("wolHost", d.wolHost)
                    .put("wolPort", d.wolPort)
                    .put("allowSelfSigned", d.allowSelfSigned)
                    .put("token", d.token)
            )
        }
        prefs.edit().putString("devices_json", arr.toString()).apply()
    }

    fun loadTheme(): ThemeSettings {
        val mode = runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        val palette = runCatching {
            ThemePalette.valueOf(prefs.getString("theme_palette", ThemePalette.SYSTEM.name) ?: ThemePalette.SYSTEM.name)
        }.getOrDefault(ThemePalette.SYSTEM)
        return ThemeSettings(mode = mode, palette = palette)
    }

    fun saveTheme(settings: ThemeSettings) {
        prefs.edit()
            .putString("theme_mode", settings.mode.name)
            .putString("theme_palette", settings.palette.name)
            .apply()
    }

    fun loadAppSettings(): AppSettings {
        val theme = loadTheme()
        val miniSize = runCatching {
            MiniPadSize.valueOf(prefs.getString("mini_pad_size", MiniPadSize.MEDIUM.name) ?: MiniPadSize.MEDIUM.name)
        }.getOrDefault(MiniPadSize.MEDIUM)
        val style = runCatching {
            SurfaceStyle.valueOf(prefs.getString("surface_style", SurfaceStyle.FROSTED.name) ?: SurfaceStyle.FROSTED.name)
        }.getOrDefault(SurfaceStyle.FROSTED)
        return AppSettings(
            theme = theme,
            surfaceStyle = style,
            defaultSensitivity = prefs.getFloat("default_sensitivity", 1.5f).coerceIn(0.5f, 3.0f),
            naturalScroll = prefs.getBoolean("natural_scroll", false),
            hapticFeedback = prefs.getBoolean("haptic_feedback", true),
            miniPadSize = miniSize,
            keepScreenOn = prefs.getBoolean("keep_screen_on", true),
            showStreamHud = prefs.getBoolean("show_stream_hud", true),
            bypassVpnForLan = prefs.getBoolean("bypass_vpn_for_lan", true),
            pollIntervalSec = prefs.getInt("poll_interval_sec", 5).coerceIn(2, 15),
            terminalFontSize = prefs.getInt("terminal_font_size", 13).coerceIn(10, 18),
        )
    }

    fun saveAppSettings(s: AppSettings) {
        prefs.edit()
            .putString("theme_mode", s.theme.mode.name)
            .putString("theme_palette", s.theme.palette.name)
            .putString("surface_style", s.surfaceStyle.name)
            .putFloat("default_sensitivity", s.defaultSensitivity)
            .putBoolean("natural_scroll", s.naturalScroll)
            .putBoolean("haptic_feedback", s.hapticFeedback)
            .putString("mini_pad_size", s.miniPadSize.name)
            .putBoolean("keep_screen_on", s.keepScreenOn)
            .putBoolean("show_stream_hud", s.showStreamHud)
            .putBoolean("bypass_vpn_for_lan", s.bypassVpnForLan)
            .putInt("poll_interval_sec", s.pollIntervalSec)
            .putInt("terminal_font_size", s.terminalFontSize)
            .apply()
    }

    companion object {
        /**
         * Parses quick-setup URI emitted by `./dem0 info`:
         * dem0://connect?name=ArchPC&lan=https://192.168.1.10:8765&wan=https://arch.ts.net&mac=AA:BB:CC:DD:EE:FF&bcast=192.168.1.255
         */
        fun parseImportString(input: String): DeviceProfile? {
            val trimmed = input.trim()
            if (!trimmed.startsWith("dem0://")) return null
            return runCatching {
                val uri = Uri.parse(trimmed)
                val lan = uri.getQueryParameter("lan").orEmpty()
                val wan = uri.getQueryParameter("wan").orEmpty()
                DeviceProfile(
                    name = uri.getQueryParameter("name")?.ifBlank { "Arch Linux" } ?: "Arch Linux",
                    lanUrl = lan,
                    wanUrl = wan,
                    useWan = wan.isNotBlank() && lan.isBlank(),
                    macAddress = uri.getQueryParameter("mac").orEmpty(),
                    wolHost = uri.getQueryParameter("bcast")?.ifBlank { "255.255.255.255" } ?: "255.255.255.255",
                    wolPort = uri.getQueryParameter("wol_port")?.toIntOrNull() ?: 9,
                    allowSelfSigned = lan.isNotBlank(),
                )
            }.getOrNull()
        }
    }
}
