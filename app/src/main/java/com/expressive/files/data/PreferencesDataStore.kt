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
import java.security.MessageDigest
import java.security.SecureRandom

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
        val JANITOR_RULES_V5_SEEDED = booleanPreferencesKey("janitor_rules_v5_seeded")
        val JANITOR_LOGS = stringPreferencesKey("janitor_logs_json")
        val TRASH_META = stringPreferencesKey("trash_meta_json")
        val CATEGORY_ORDER = stringPreferencesKey("smart_category_order_json")
        val HOME_SECTION_ORDER = stringPreferencesKey("home_section_order_json")
        val JANITOR_RULES_V7_SEEDED = booleanPreferencesKey("janitor_rules_v7_seeded")
        val JANITOR_RULES_V8_PRUNED = booleanPreferencesKey("janitor_rules_v8_pruned")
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

    val vaultSecurityFlow: Flow<VaultSecuritySettings> = context.aeroDataStore.data.map { prefs ->
        val type = prefs[Keys.VAULT_LOCK_TYPE]?.let {
            runCatching { VaultAuthType.valueOf(it) }.getOrNull()
        } ?: VaultAuthType.NONE
        VaultSecuritySettings(
            lockType = type,
            credentialHash = prefs[Keys.VAULT_CREDENTIAL_HASH].orEmpty(),
            salt = prefs[Keys.VAULT_CREDENTIAL_SALT].orEmpty(),
            useFingerprint = prefs[Keys.VAULT_USE_FINGERPRINT] ?: false,
            useFaceLock = prefs[Keys.VAULT_USE_FACELOCK] ?: false
        )
    }

    suspend fun saveVaultSecurity(
        lockType: VaultAuthType,
        rawSecret: String?,
        useFingerprint: Boolean,
        useFaceLock: Boolean
    ) {
        context.aeroDataStore.edit { prefs ->
            prefs[Keys.VAULT_LOCK_TYPE] = lockType.name
            if (rawSecret != null) {
                val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val saltHex = saltBytes.joinToString("") { "%02x".format(it) }
                prefs[Keys.VAULT_CREDENTIAL_SALT] = saltHex
                prefs[Keys.VAULT_CREDENTIAL_HASH] = sha256Hex("$saltHex:$rawSecret")
            }
            prefs[Keys.VAULT_USE_FINGERPRINT] = useFingerprint
            prefs[Keys.VAULT_USE_FACELOCK] = useFaceLock
        }
    }

    fun verifyVaultSecret(settings: VaultSecuritySettings, candidate: String): Boolean {
        if (!settings.isConfigured) return false
        return sha256Hex("${settings.salt}:$candidate") == settings.credentialHash
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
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
                if (prefs[Keys.JANITOR_RULES_V8_PRUNED] == true) return@edit
                val existingRaw = prefs[Keys.JANITOR_RULES]
                val current = if (existingRaw.isNullOrBlank()) {
                    defaultJanitorRules()
                } else {
                    val parsed = decodeRulesSafely(existingRaw).toMutableList()
                    val existingIds = parsed.map { it.id }.toSet()
                    defaultJanitorRules().forEach { builtIn ->
                        if (builtIn.id !in existingIds) parsed += builtIn
                    }
                    parsed
                }
                prefs[Keys.JANITOR_RULES] = json.encodeToString(current)
                prefs[Keys.JANITOR_RULES_V7_SEEDED] = true
                prefs[Keys.JANITOR_RULES_V8_PRUNED] = true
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
                    id = "rule_installer_org",
                    name = "Installer Organizer",
                    isEnabled = false,
                    triggerType = JanitorTriggerType.ON_FILE_CREATED,
                    sourceFolderPath = download,
                    extensions = listOf("apk", "xapk"),
                    actionType = JanitorActionType.MOVE_TO_FOLDER,
                    destinationFolderPath = "$download/Installers",
                    minAgeDays = 0
                ),
                JanitorRule(
                    id = "rule_zip_auto_extract",
                    name = "Archive Auto-Extractor",
                    isEnabled = false,
                    triggerType = JanitorTriggerType.ON_FILE_CREATED,
                    sourceFolderPath = download,
                    extensions = listOf("zip"),
                    actionType = JanitorActionType.EXTRACT_ZIP,
                    destinationFolderPath = "$root/Archives/Extracted",
                    minAgeDays = 0
                ),
                JanitorRule(
                    id = "rule_screenshot_webp",
                    name = "Screenshot WebP Saver",
                    isEnabled = false,
                    triggerType = JanitorTriggerType.PERIODIC_DAILY,
                    sourceFolderPath = picturesScreenshots,
                    extensions = listOf("png"),
                    actionType = JanitorActionType.COMPRESS_WEBP,
                    destinationFolderPath = "$picturesScreenshots/Compressed",
                    minAgeDays = 14
                ),
                JanitorRule(
                    id = "rule_old_apks",
                    name = "Stale APK Cleaner",
                    isEnabled = false,
                    triggerType = JanitorTriggerType.PERIODIC_DAILY,
                    sourceFolderPath = download,
                    extensions = listOf("apk", "xapk"),
                    actionType = JanitorActionType.MOVE_TO_TRASH,
                    destinationFolderPath = "",
                    minAgeDays = 7
                )
            )
        }
    }
}
