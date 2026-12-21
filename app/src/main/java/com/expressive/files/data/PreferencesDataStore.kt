package com.expressive.files.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expressive.files.data.security.LegacyVaultAuthBridge
import com.expressive.files.data.security.VaultSecretsState
import com.expressive.files.data.security.VaultSecretsStore
import com.expressive.files.data.security.VaultUnlockAttemptResult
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
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val CORNER_RADIUS = floatPreferencesKey("corner_radius_dp")
        val NAV_BAR_FLOATING = booleanPreferencesKey("nav_bar_floating")
        val SHOW_NAV_LABELS = booleanPreferencesKey("show_nav_bar_labels")
        val UI_DENSITY = stringPreferencesKey("ui_density")
        val START_IN_FILES = booleanPreferencesKey("start_in_files")
        val MOTION_FEEL = stringPreferencesKey("motion_feel")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val SHOW_FILE_EXTENSIONS = booleanPreferencesKey("show_file_extensions")
        val SHOW_HIDDEN_FILES = booleanPreferencesKey("show_hidden_files")
        val BOOKMARKS = stringSetPreferencesKey("bookmarks")
        val COLOR_TAGS = stringPreferencesKey("color_tags_json")
        val JANITOR_RULES = stringPreferencesKey("janitor_rules_json")
        val JANITOR_RULES_V5_SEEDED = booleanPreferencesKey("janitor_rules_v5_seeded")
        val JANITOR_LOGS = stringPreferencesKey("janitor_logs_json")
        val TRASH_META = stringPreferencesKey("trash_meta_json")
        val CATEGORY_ORDER = stringPreferencesKey("smart_category_order_json")
        val HOME_SECTION_ORDER = stringPreferencesKey("home_section_order_json")
        val JANITOR_RULES_V7_SEEDED = booleanPreferencesKey("janitor_rules_v7_seeded")
        val JANITOR_RULES_V8_PRUNED = booleanPreferencesKey("janitor_rules_v8_pruned")
        val AUTOMATION_V9_CLEAN_DEFAULTS = booleanPreferencesKey("automation_v9_clean_defaults")
        val VAULT_LOCK_TYPE = stringPreferencesKey("vault_lock_type")
        val VAULT_CREDENTIAL_HASH = stringPreferencesKey("vault_credential_hash")
        val VAULT_CREDENTIAL_SALT = stringPreferencesKey("vault_credential_salt")
        val VAULT_USE_FINGERPRINT = booleanPreferencesKey("vault_use_fingerprint")
        val VAULT_USE_FACELOCK = booleanPreferencesKey("vault_use_facelock")
    }

    val appearanceFlow: Flow<AppearanceSettings> = context.aeroDataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        val accent = prefs[Keys.ACCENT_PRESET]?.let {
            runCatching { AccentPreset.valueOf(it) }.getOrNull()
        } ?: AccentPreset.ROYAL_VIOLET
        val density = prefs[Keys.UI_DENSITY]?.let {
            runCatching { UiDensity.valueOf(it) }.getOrNull()
        } ?: UiDensity.STANDARD
        val motion = prefs[Keys.MOTION_FEEL]?.let {
            runCatching { MotionFeel.valueOf(it) }.getOrNull()
        } ?: MotionFeel.EXPRESSIVE
        AppearanceSettings(
            themeMode = mode,
            amoledBlack = prefs[Keys.AMOLED_BLACK] ?: false,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            accentPreset = accent,
            cornerRadiusDp = prefs[Keys.CORNER_RADIUS] ?: 26f,
            navBarFloating = prefs[Keys.NAV_BAR_FLOATING] ?: true,
            showNavBarLabels = prefs[Keys.SHOW_NAV_LABELS] ?: true,
            uiDensity = density,
            startInFiles = prefs[Keys.START_IN_FILES] ?: false,
            motionFeel = motion,
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 2).coerceIn(2, 4),
            showFileExtensions = prefs[Keys.SHOW_FILE_EXTENSIONS] ?: true,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: false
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
            decodeRulesSafely(raw)
        }
    }

    val janitorLogsFlow: Flow<List<JanitorLogEntry>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.JANITOR_LOGS] ?: return@map emptyList()
        decodeLogsSafely(raw)
    }

    val categoryOrderFlow: Flow<List<FileCategory>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.CATEGORY_ORDER] ?: return@map emptyList()
        runCatching {
            json.decodeFromString<List<String>>(raw).mapNotNull { name ->
                runCatching { FileCategory.valueOf(name) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    val homeSectionOrderFlow: Flow<List<HomeSection>> = context.aeroDataStore.data.map { prefs ->
        val raw = prefs[Keys.HOME_SECTION_ORDER]
        val parsed = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                json.decodeFromString<List<String>>(raw).mapNotNull { name ->
                    runCatching { HomeSection.valueOf(name) }.getOrNull()
                }
            }.getOrDefault(emptyList())
        }
        if (parsed.isEmpty()) HomeSection.entries
        else (parsed + HomeSection.entries.filter { it !in parsed }).distinct()
    }

    private val vaultSecretsStore by lazy {
        VaultSecretsStore.create(
            context = context,
            legacyBridge = object : LegacyVaultAuthBridge {
                override suspend fun readLegacy(): VaultSecretsState? {
                    val prefs = context.aeroDataStore.data.first()
                    val hash = prefs[Keys.VAULT_CREDENTIAL_HASH].orEmpty()
                    val lockName = prefs[Keys.VAULT_LOCK_TYPE] ?: VaultAuthType.NONE.name
                    if (hash.isEmpty() && lockName == VaultAuthType.NONE.name) return null
                    return VaultSecretsState(
                        lockTypeName = lockName,
                        credentialHash = hash,
                        salt = prefs[Keys.VAULT_CREDENTIAL_SALT].orEmpty(),
                        useFingerprint = prefs[Keys.VAULT_USE_FINGERPRINT] ?: false,
                        useFaceLock = prefs[Keys.VAULT_USE_FACELOCK] ?: false
                    )
                }

                override suspend fun clearLegacy() {
                    context.aeroDataStore.edit { prefs ->
                        prefs.remove(Keys.VAULT_LOCK_TYPE)
                        prefs.remove(Keys.VAULT_CREDENTIAL_HASH)
                        prefs.remove(Keys.VAULT_CREDENTIAL_SALT)
                        prefs.remove(Keys.VAULT_USE_FINGERPRINT)
                        prefs.remove(Keys.VAULT_USE_FACELOCK)
                    }
                }
            }
        )
    }

    val vaultSecurityFlow: Flow<VaultSecuritySettings> get() = vaultSecretsStore.vaultSecurityFlow

    suspend fun saveVaultSecurity(
        lockType: VaultAuthType,
        rawSecret: String?,
        useFingerprint: Boolean,
        useFaceLock: Boolean
    ) {
        vaultSecretsStore.saveVaultSecurity(lockType, rawSecret, useFingerprint, useFaceLock)
    }

    suspend fun verifyAndRecordVaultAttempt(candidate: String): VaultUnlockAttemptResult {
        return vaultSecretsStore.verifyAndRecordAttempt(candidate)
    }

    suspend fun resetVaultLockout() = vaultSecretsStore.resetLockout()

    suspend fun resetLostVault() = vaultSecretsStore.resetAfterConfirmation(context)

    fun verifyVaultSecret(settings: VaultSecuritySettings, candidate: String): Boolean {
        return vaultSecretsStore.verifyVaultSecret(settings, candidate)
    }

    private fun decodeRulesSafely(raw: String): List<JanitorRule> {
        return runCatching {
            val arr = org.json.JSONArray(raw)
            val filtered = org.json.JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val action = obj.optString("actionType")
                if (id == "rule_auto_whatsapp" ||
                    id == "rule_auto_drive" ||
                    action == "SEND_TO_WHATSAPP" ||
                    action == "UPLOAD_TO_DRIVE"
                ) continue
                filtered.put(obj)
            }
            json.decodeFromString<List<JanitorRule>>(filtered.toString())
        }.getOrElse { defaultJanitorRules() }
    }

    private fun decodeLogsSafely(raw: String): List<JanitorLogEntry> {
        return runCatching {
            val arr = org.json.JSONArray(raw)
            val filtered = org.json.JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val recs = obj.optJSONArray("actionRecords")
                val hasLegacyAction = recs != null && (0 until recs.length()).any { idx ->
                    val action = recs.optJSONObject(idx)?.optString("actionType")
                    action == "SEND_TO_WHATSAPP" || action == "UPLOAD_TO_DRIVE"
                }
                if (!hasLegacyAction) filtered.put(obj)
            }
            json.decodeFromString<List<JanitorLogEntry>>(filtered.toString())
        }.getOrDefault(emptyList())
    }

    suspend fun ensureLatestDefaultRules() {
        runCatching {
            context.aeroDataStore.edit { prefs ->
                if (prefs[Keys.AUTOMATION_V9_CLEAN_DEFAULTS] == true) return@edit
                val existingRaw = prefs[Keys.JANITOR_RULES]
                val legacyDefaultIds = setOf(
                    "rule_installer_org",
                    "rule_zip_auto_extract",
                    "rule_screenshot_webp",
                    "rule_old_apks"
                )
                val cleaned = if (existingRaw.isNullOrBlank()) {
                    emptyList()
                } else {
                    decodeRulesSafely(existingRaw).filterNot { rule ->
                        rule.id in legacyDefaultIds && !rule.isEnabled && rule.lastRunTimestamp == 0L
                    }
                }
                prefs[Keys.JANITOR_RULES] = json.encodeToString(cleaned)
                prefs[Keys.JANITOR_RULES_V7_SEEDED] = true
                prefs[Keys.JANITOR_RULES_V8_PRUNED] = true
                prefs[Keys.AUTOMATION_V9_CLEAN_DEFAULTS] = true
            }
        }
    }

    suspend fun saveCategoryOrder(order: List<FileCategory>) {
        context.aeroDataStore.edit { prefs ->
            prefs[Keys.CATEGORY_ORDER] = json.encodeToString(order.map { it.name })
        }
    }

    suspend fun saveHomeSectionOrder(order: List<HomeSection>) {
        context.aeroDataStore.edit { prefs ->
            prefs[Keys.HOME_SECTION_ORDER] = json.encodeToString(order.map { it.name })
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

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.aeroDataStore.edit { it[Keys.ACCENT_PRESET] = preset.name }
    }

    suspend fun setCornerRadius(radiusDp: Float) {
        context.aeroDataStore.edit { it[Keys.CORNER_RADIUS] = radiusDp.coerceIn(14f, 32f) }
    }

    suspend fun setNavBarFloating(floating: Boolean) {
        context.aeroDataStore.edit { it[Keys.NAV_BAR_FLOATING] = floating }
    }

    suspend fun setShowNavBarLabels(show: Boolean) {
        context.aeroDataStore.edit { it[Keys.SHOW_NAV_LABELS] = show }
    }

    suspend fun setUiDensity(density: UiDensity) {
        context.aeroDataStore.edit { it[Keys.UI_DENSITY] = density.name }
    }

    suspend fun setStartInFiles(enabled: Boolean) {
        context.aeroDataStore.edit { it[Keys.START_IN_FILES] = enabled }
    }

    suspend fun setMotionFeel(feel: MotionFeel) {
        context.aeroDataStore.edit { it[Keys.MOTION_FEEL] = feel.name }
    }

    suspend fun setGridColumns(cols: Int) {
        context.aeroDataStore.edit { it[Keys.GRID_COLUMNS] = cols.coerceIn(2, 4) }
    }

    suspend fun setShowFileExtensions(show: Boolean) {
        context.aeroDataStore.edit { it[Keys.SHOW_FILE_EXTENSIONS] = show }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        context.aeroDataStore.edit { it[Keys.SHOW_HIDDEN_FILES] = show }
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
            val current = prefs[Keys.JANITOR_LOGS]?.let { decodeLogsSafely(it) } ?: emptyList()
            val updated = (listOf(entry) + current).take(30)
            prefs[Keys.JANITOR_LOGS] = json.encodeToString(updated)
        }
    }

    suspend fun markLogUndone(timestampMillis: Long, ruleName: String) {
        context.aeroDataStore.edit { prefs ->
            val current = prefs[Keys.JANITOR_LOGS]?.let { decodeLogsSafely(it) } ?: return@edit
            val updated = current.map { log ->
                if (log.timestampMillis == timestampMillis && log.ruleName == ruleName) {
                    log.copy(undone = true)
                } else {
                    log
                }
            }
            prefs[Keys.JANITOR_LOGS] = json.encodeToString(updated)
        }
    }

    suspend fun getTrashMetadata(): Map<String, TrashMetadata> {
        val raw = context.aeroDataStore.data.first()[Keys.TRASH_META] ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, TrashMetadata>>(raw) }.getOrDefault(emptyMap())
    }

    suspend fun updateTrashMetadata(path: String, entry: TrashMetadata? = null) =
        updateTrashBatch(mapOf(path to entry))

    suspend fun updateTrashBatch(changes: Map<String, TrashMetadata?>) {
        if (changes.isEmpty()) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            context.aeroDataStore.edit { prefs ->
                val map = prefs[Keys.TRASH_META]?.let {
                    json.decodeFromString<Map<String, TrashMetadata>>(it)
                }.orEmpty().toMutableMap()
                changes.forEach { (path, entry) ->
                    if (entry == null) map.remove(path) else map[path] = entry
                }
                prefs[Keys.TRASH_META] = json.encodeToString(map)
            }
        }
    }

    companion object {
        fun defaultJanitorRules(): List<JanitorRule> = emptyList()
    }
}
