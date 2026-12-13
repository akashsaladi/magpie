package com.akashsaladi.magpie.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val glass: Boolean = true,
    val defaultMode: Mode = Mode.AUTO,
    val defaultQuality: Quality = Quality.BEST,
    val parallel: Int = 2,
    val skipPicker: Boolean = false,
    val speed: Speed = Speed.FAST,
    val playlist: Boolean = false,
    val embedSubs: Boolean = false,
    val sponsorBlock: Boolean = false,
    val coverArt: Boolean = true,
)

/** Settings in SharedPreferences, exposed as a StateFlow. */
object SettingsStore {
    private lateinit var prefs: android.content.SharedPreferences
    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> = _state

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val d = Settings()
        _state.value = Settings(
            theme = enumOr(prefs.getString("theme", null), d.theme),
            dynamicColor = prefs.getBoolean("dynamicColor", d.dynamicColor),
            glass = prefs.getBoolean("glass", d.glass),
            defaultMode = enumOr(prefs.getString("defaultMode", null), d.defaultMode),
            defaultQuality = enumOr(prefs.getString("defaultQuality", null), d.defaultQuality),
            parallel = prefs.getInt("parallel", d.parallel),
            skipPicker = prefs.getBoolean("skipPicker", d.skipPicker),
            speed = enumOr(prefs.getString("speed", null), d.speed),
            playlist = prefs.getBoolean("playlist", d.playlist),
            embedSubs = prefs.getBoolean("embedSubs", d.embedSubs),
            sponsorBlock = prefs.getBoolean("sponsorBlock", d.sponsorBlock),
            coverArt = prefs.getBoolean("coverArt", d.coverArt),
        )
    }

    fun update(change: (Settings) -> Settings) {
        val s = change(_state.value)
        _state.value = s
        prefs.edit()
            .putString("theme", s.theme.name)
            .putBoolean("dynamicColor", s.dynamicColor)
            .putBoolean("glass", s.glass)
            .putString("defaultMode", s.defaultMode.name)
            .putString("defaultQuality", s.defaultQuality.name)
            .putInt("parallel", s.parallel)
            .putBoolean("skipPicker", s.skipPicker)
            .putString("speed", s.speed.name)
            .putBoolean("playlist", s.playlist)
            .putBoolean("embedSubs", s.embedSubs)
            .putBoolean("sponsorBlock", s.sponsorBlock)
            .putBoolean("coverArt", s.coverArt)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
