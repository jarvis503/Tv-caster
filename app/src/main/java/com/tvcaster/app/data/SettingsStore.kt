package com.tvcaster.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tvcaster.app.BuildConfig
import com.tvcaster.app.browser.UserAgentMode
import com.tvcaster.app.ui.theme.ThemeMode
import com.tvcaster.app.util.SearchEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "tvcaster_settings")

enum class CastRoutePreference(val label: String) {
    ASK("Ask / per session"),
    DIRECT("Direct"),
    VIA_PHONE("Via phone")
}

@Serializable
data class SubtitleStyleSettings(
    val fontScale: Float = 1.0f,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val backgroundColor: Int = 0x80000000.toInt(),
    val edgeType: Int = 1, // Outline
    val offsetMs: Long = 0L
)

@Serializable
data class PersistedTabs(
    val urls: List<String> = emptyList(),
    val activeIndex: Int = 0
)

class SettingsStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val OPEN_TABS = stringPreferencesKey("open_tabs_json")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val USER_AGENT_MODE = stringPreferencesKey("user_agent_mode")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val HOME_PAGE_URL = stringPreferencesKey("home_page_url")
        val RESTORE_TABS = booleanPreferencesKey("restore_tabs")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AD_BLOCK_ENABLED = booleanPreferencesKey("ad_block_enabled")
        val CUSTOM_BLOCKED_HOSTS = stringSetPreferencesKey("custom_blocked_hosts")
        val ACTIVE_TAB_INDEX = intPreferencesKey("active_tab_index")
        val CAST_ROUTE_PREF = stringPreferencesKey("cast_route_pref")
        val DEFAULT_ROUTE_THROUGH_PHONE = booleanPreferencesKey("default_route_through_phone")
        val DLNA_ALWAYS_PROXY = booleanPreferencesKey("dlna_always_proxy")
        val EXPERIMENTAL_DLNA_HLS = booleanPreferencesKey("experimental_dlna_hls")
        val BATTERY_OPT_ASKED = booleanPreferencesKey("battery_opt_asked")
        val PREFERRED_AUDIO_LANG = stringPreferencesKey("preferred_audio_lang")
        val SUB_FONT_SCALE = floatPreferencesKey("sub_font_scale")
        val SUB_TEXT_COLOR = intPreferencesKey("sub_text_color")
        val SUB_BG_COLOR = intPreferencesKey("sub_bg_color")
        val SUB_EDGE_TYPE = intPreferencesKey("sub_edge_type")
        val SUB_OFFSET_MS = longPreferencesKey("sub_offset_ms")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val DEBUG_UNLOCKED = booleanPreferencesKey("debug_unlocked")
    }

    val searchEngine: Flow<SearchEngine> = context.dataStore.data.map { prefs ->
        prefs[Keys.SEARCH_ENGINE]?.let { name ->
            SearchEngine.entries.firstOrNull { it.name == name }
        } ?: SearchEngine.GOOGLE
    }

    val userAgentMode: Flow<UserAgentMode> = context.dataStore.data.map { prefs ->
        prefs[Keys.USER_AGENT_MODE]?.let { name ->
            UserAgentMode.entries.firstOrNull { it.name == name }
        } ?: UserAgentMode.ANDROID
    }

    val desktopMode: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.DESKTOP_MODE] ?: false
    }

    val homePageUrl: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.HOME_PAGE_URL].orEmpty()
    }

    val restoreTabs: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.RESTORE_TABS] ?: true
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        prefs[Keys.THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        } ?: ThemeMode.SYSTEM
    }

    val adBlockEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.AD_BLOCK_ENABLED] ?: true
    }

    val customBlockedHosts: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[Keys.CUSTOM_BLOCKED_HOSTS] ?: emptySet()
    }

    val castRoutePreference: Flow<CastRoutePreference> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.CAST_ROUTE_PREF]
        if (raw != null) {
            CastRoutePreference.entries.firstOrNull { it.name == raw } ?: CastRoutePreference.ASK
        } else if (prefs[Keys.DEFAULT_ROUTE_THROUGH_PHONE] == true) {
            CastRoutePreference.VIA_PHONE
        } else {
            CastRoutePreference.ASK
        }
    }

    val defaultRouteThroughPhone: Flow<Boolean> = castRoutePreference.map { pref ->
        pref == CastRoutePreference.VIA_PHONE
    }

    val dlnaAlwaysProxy: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.DLNA_ALWAYS_PROXY] ?: true
    }

    val experimentalDlnaHls: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.EXPERIMENTAL_DLNA_HLS] ?: false
    }

    val batteryOptimizationAsked: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.BATTERY_OPT_ASKED] ?: false
    }

    val preferredAudioLanguage: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.PREFERRED_AUDIO_LANG].orEmpty()
    }

    val subtitleStyle: Flow<SubtitleStyleSettings> = context.dataStore.data.map { prefs ->
        SubtitleStyleSettings(
            fontScale = prefs[Keys.SUB_FONT_SCALE] ?: 1.0f,
            textColor = prefs[Keys.SUB_TEXT_COLOR] ?: 0xFFFFFFFF.toInt(),
            backgroundColor = prefs[Keys.SUB_BG_COLOR] ?: 0x80000000.toInt(),
            edgeType = prefs[Keys.SUB_EDGE_TYPE] ?: 1,
            offsetMs = prefs[Keys.SUB_OFFSET_MS] ?: 0L
        )
    }

    val onboardingCompleted: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ONBOARDING_COMPLETED] ?: false
    }

    val debugUnlocked: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.DEBUG_UNLOCKED] ?: BuildConfig.DEBUG
    }

    suspend fun loadTabs(): PersistedTabs {
        val prefs = context.dataStore.data.first()
        if (prefs[Keys.RESTORE_TABS] == false) return PersistedTabs()
        val raw = prefs[Keys.OPEN_TABS].orEmpty()
        if (raw.isBlank()) return PersistedTabs()
        return runCatching { json.decodeFromString<PersistedTabs>(raw) }.getOrDefault(PersistedTabs())
    }

    suspend fun saveTabs(tabs: PersistedTabs) {
        context.dataStore.edit { prefs ->
            prefs[Keys.OPEN_TABS] = json.encodeToString(tabs)
            prefs[Keys.ACTIVE_TAB_INDEX] = tabs.activeIndex
        }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.dataStore.edit { it[Keys.SEARCH_ENGINE] = engine.name }
    }

    suspend fun setUserAgentMode(mode: UserAgentMode) {
        context.dataStore.edit { it[Keys.USER_AGENT_MODE] = mode.name }
    }

    suspend fun setDesktopMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DESKTOP_MODE] = enabled }
    }

    suspend fun setHomePageUrl(url: String) {
        context.dataStore.edit { it[Keys.HOME_PAGE_URL] = url.trim() }
    }

    suspend fun setRestoreTabs(enabled: Boolean) {
        context.dataStore.edit { it[Keys.RESTORE_TABS] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AD_BLOCK_ENABLED] = enabled }
    }

    suspend fun setCastRoutePreference(pref: CastRoutePreference) {
        context.dataStore.edit {
            it[Keys.CAST_ROUTE_PREF] = pref.name
            it[Keys.DEFAULT_ROUTE_THROUGH_PHONE] = (pref == CastRoutePreference.VIA_PHONE)
        }
    }

    suspend fun setDefaultRouteThroughPhone(enabled: Boolean) {
        setCastRoutePreference(
            if (enabled) CastRoutePreference.VIA_PHONE else CastRoutePreference.DIRECT
        )
    }

    suspend fun setDlnaAlwaysProxy(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DLNA_ALWAYS_PROXY] = enabled }
    }

    suspend fun setExperimentalDlnaHls(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EXPERIMENTAL_DLNA_HLS] = enabled }
    }

    suspend fun markBatteryOptimizationAsked() {
        context.dataStore.edit { it[Keys.BATTERY_OPT_ASKED] = true }
    }

    suspend fun setPreferredAudioLanguage(lang: String) {
        context.dataStore.edit { it[Keys.PREFERRED_AUDIO_LANG] = lang.trim() }
    }

    suspend fun updateSubtitleStyle(style: SubtitleStyleSettings) {
        context.dataStore.edit {
            it[Keys.SUB_FONT_SCALE] = style.fontScale.coerceIn(0.6f, 2.0f)
            it[Keys.SUB_TEXT_COLOR] = style.textColor
            it[Keys.SUB_BG_COLOR] = style.backgroundColor
            it[Keys.SUB_EDGE_TYPE] = style.edgeType
            it[Keys.SUB_OFFSET_MS] = style.offsetMs
        }
    }

    suspend fun setOnboardingCompleted(done: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = done }
    }

    suspend fun setDebugUnlocked(unlocked: Boolean) {
        context.dataStore.edit { it[Keys.DEBUG_UNLOCKED] = unlocked }
    }

    suspend fun addBlockedHost(host: String) {
        val normalized = host.trim().lowercase()
        if (normalized.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_BLOCKED_HOSTS] ?: emptySet()
            prefs[Keys.CUSTOM_BLOCKED_HOSTS] = current + normalized
        }
    }

    suspend fun addBlockedHosts(hosts: Collection<String>) {
        val normalized = hosts.mapNotNull { it.trim().lowercase().takeIf(String::isNotEmpty) }
        if (normalized.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_BLOCKED_HOSTS] ?: emptySet()
            prefs[Keys.CUSTOM_BLOCKED_HOSTS] = current + normalized
        }
    }

    suspend fun removeBlockedHost(host: String) {
        val normalized = host.trim().lowercase()
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_BLOCKED_HOSTS] ?: emptySet()
            prefs[Keys.CUSTOM_BLOCKED_HOSTS] = current - normalized
        }
    }

    suspend fun clearPersistedTabs() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.OPEN_TABS)
            prefs.remove(Keys.ACTIVE_TAB_INDEX)
        }
    }
}
