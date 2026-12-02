package com.expressive.files.data

import android.content.Context
import android.os.Environment
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expressive.files.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.aeroDataStore by preferencesDataStore(name = "aerofiles_datastore")

class PreferencesDataStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CORNER_RADIUS = floatPreferencesKey("corner_radius_dp")
        val NAV_BAR_FLOATING = booleanPreferencesKey("nav_bar_floating")
        val BOOKMARKS = stringSetPreferencesKey("bookmarks")
        val COLOR_TAGS = stringPreferencesKey("color_tags_json")
        val JANITOR_RULES = stringPreferencesKey("janitor_rules_json")
        val JANITOR_LOGS = stringPreferencesKey("janitor_logs_json")
        val TRASH_META = stringPreferencesKey("trash_meta_json")
        val CATEGORY_ORDER = stringPreferencesKey("smart_category_order_json")
    }

    val appearanceFlow: Flow<AppearanceSettings> = context.aeroDataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        AppearanceSettings(
            themeMode = mode,
            amoledBlack = prefs[Keys.AMOLED_BLACK] ?: false,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            cornerRadiusDp = prefs[Keys.CORNER_RADIUS] ?: 26f,
            navBarFloating = prefs[Keys.NAV_BAR_FLOATING] ?: true
        )
    }

    val bookmarksFlow: Flow<Set<String>> = context.aeroDataStore.data.map { it[Keys.BOOKMARKS] ?: emptySet() }

    val colorTagsFlow: Flow<Map<String, ColorTag>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.COLOR_TAGS] ?: return@map emptyMap()
        runCatching { json.decodeFromString<Map<String, ColorTag>>(raw) }.getOrDefault(emptyMap())
    }

    val janitorRulesFlow: Flow<List<JanitorRule>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.JANITOR_RULES]
        if (raw.isNullOrBlank()) {
            defaultJanitorRules()
        } else {
            runCatching { json.decodeFromString<List<JanitorRule>>(raw) }
                .getOrElse { defaultJanitorRules() }
        }
    }

    val janitorLogsFlow: Flow<List<JanitorLogEntry>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.JANITOR_LOGS] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<JanitorLogEntry>>(raw) }.getOrDefault(emptyList())
    }

    val categoryOrderFlow: Flow<List<FileCategory>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.CATEGORY_ORDER] ?: return@map emptyList()
        runCatching {
            json.decodeFromString<List<String>>(raw).mapNotNull { name ->
                runCatching { FileCategory.valueOf(name) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    suspend fun saveCategoryOrder(order: List<FileCategory>) {
        context.aeroDataStore.edit { prefs ->
            prefs[Keys.CATEGORY_ORDER] = json.encodeToString(order.map { it.name })
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.aeroDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAmoledBlack(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.AMOLED_BLACK] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setCornerRadius(radiusDp: Float) {
        context.aeroDataStore.edit { it[Keys.CORNER_RADIUS] = radiusDp.coerceIn(14f, 32f) }
    }

    suspend fun setNavBarFloating(floating: Boolean) {
        context.aeroDataStore.edit { it[Keys.NAV_BAR_FLOATING] = floating }
    }

    suspend fun toggleBookmark(path: String) {
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.BOOKMARKS] ?: emptySet()
            prefs[Keys.BOOKMARKS] = if (path in current) current - path else current + path
        }
    }

    suspend fun setColorTag(path: String, tag: ColorTag?) {
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.COLOR_TAGS]?.let {
                runCatching { json.decodeFromString<Map<String, ColorTag>>(it) }.getOrDefault(emptyMap())
            }?.toMutableMap() ?: mutableMapOf()
            if (tag == null) current.remove(path) else current[path] = tag
            prefs[Keys.COLOR_TAGS] = json.encodeToString(current)
        }
    }

    suspend fun setBatchColorTag(paths: Collection<String>, tag: ColorTag?) {
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.COLOR_TAGS]?.let {
                runCatching { json.decodeFromString<Map<String, ColorTag>>(it) }.getOrDefault(emptyMap())
            }?.toMutableMap() ?: mutableMapOf()
            for (path in paths) {
                if (tag == null) current.remove(path) else current[path] = tag
            }
            prefs[Keys.COLOR_TAGS] = json.encodeToString(current)
        }
    }

    suspend fun getJanitorRules(): List<JanitorRule> = janitorRulesFlow.first()

    suspend fun saveJanitorRules(rules: List<JanitorRule>) {
        context.aeroDataStore.edit { it[Keys.JANITOR_RULES] = json.encodeToString(rules) }
    }

    suspend fun appendJanitorLog(entry: JanitorLogEntry) {
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.JANITOR_LOGS]?.let {
                runCatching { json.decodeFromString<List<JanitorLogEntry>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            val updated = (listOf(entry) + current).take(25)
            prefs[Keys.JANITOR_LOGS] = json.encodeToString(updated)
        }
    }

    suspend fun getTrashMetadata(): Map<String, TrashMetadata> {
        val raw = context.aeroDataStore.data.first()[Keys.TRASH_META] ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, TrashMetadata>>(raw) }.getOrDefault(emptyMap())
    }

    suspend fun saveTrashMetadata(map: Map<String, TrashMetadata>) {
        context.aeroDataStore.edit { it[Keys.TRASH_META] = json.encodeToString(map) }
    }

    companion object {
        fun defaultJanitorRules(): List<JanitorRule> {
            val download = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
            val root = Environment.getExternalStorageDirectory().absolutePath
            val picturesScreenshots = "${Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath}/Screenshots"
            return listOf(
                JanitorRule(
                    id = "rule_study_docs",
                    name = "Sort Study Docs",
                    isEnabled = false,
                    sourceFolderPath = download,
                    extensions = listOf("pdf", "pptx", "docx", "epub"),
                    actionType = JanitorActionType.MOVE_TO_FOLDER,
                    destinationFolderPath = "$root/Study",
                    minAgeDays = 0
                ),
                JanitorRule(
                    id = "rule_old_apks",
                    name = "Clean Old APKs",
                    isEnabled = false,
                    sourceFolderPath = download,
                    extensions = listOf("apk", "xapk"),
                    actionType = JanitorActionType.MOVE_TO_TRASH,
                    destinationFolderPath = "",
                    minAgeDays = 7
                ),
                JanitorRule(
                    id = "rule_screenshots",
                    name = "Archive Screenshots",
                    isEnabled = false,
                    sourceFolderPath = picturesScreenshots,
                    extensions = listOf("png", "jpg"),
                    namePrefixFilter = "Screenshot_",
                    actionType = JanitorActionType.MOVE_TO_FOLDER,
                    destinationFolderPath = "$picturesScreenshots/Archive",
                    minAgeDays = 14
                )
            )
        }
    }
}
