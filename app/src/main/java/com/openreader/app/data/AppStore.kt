package com.openreader.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.openreader.app.tts.NormalizeConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.openReaderDataStore by preferencesDataStore(name = "openreader")

/**
 * 轻量设置与书源存储（DataStore Preferences）。
 * 书籍 / 书架 / 历史 / 词典 / 缓存任务已经迁到 Room；这里只保留设置项与书源 JSON。
 */
class AppStore(context: Context) {

    private val ds = context.openReaderDataStore

    private val sourcesKey = stringPreferencesKey("sources_json")
    private val legacyLibraryKey = stringPreferencesKey("library_json")
    private val speechRateKey = floatPreferencesKey("speech_rate")
    private val speechPitchKey = floatPreferencesKey("speech_pitch")
    private val speechVolumeKey = floatPreferencesKey("speech_volume")
    private val voiceNameKey = stringPreferencesKey("voice_name")
    private val readerSettingsKey = stringPreferencesKey("reader_settings_json")
    private val searchEngineKey = stringPreferencesKey("search_engine")
    private val wifiOnlyKey = booleanPreferencesKey("wifi_only_cache")
    private val httpsOnlyKey = booleanPreferencesKey("https_only")
    private val normalizerConfigKey = stringPreferencesKey("normalizer_config_json")
    private val migratedKey = booleanPreferencesKey("migrated_v1")

    // ---------- 书源 ----------
    val sources: Flow<List<BookSource>> = ds.data.map { prefs ->
        decodeSources(prefs[sourcesKey] ?: "[]")
    }

    suspend fun addSources(sources: List<BookSource>) {
        if (sources.isEmpty()) return
        ds.edit { prefs ->
            val list = decodeSources(prefs[sourcesKey] ?: "[]")
            val merged = LinkedHashMap<String, BookSource>()
            list.forEach { merged[it.url] = it }
            sources.forEach { merged[it.url] = it }
            prefs[sourcesKey] = encodeSources(merged.values.toList())
        }
    }

    suspend fun removeSource(sourceId: String) {
        ds.edit { prefs ->
            val list = decodeSources(prefs[sourcesKey] ?: "[]").filterNot { it.id == sourceId }
            prefs[sourcesKey] = encodeSources(list)
        }
    }

    suspend fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        ds.edit { prefs ->
            val list = decodeSources(prefs[sourcesKey] ?: "[]").map {
                if (it.id == sourceId) it.copy(enabled = enabled) else it
            }
            prefs[sourcesKey] = encodeSources(list)
        }
    }

    suspend fun getSources(): List<BookSource> = sources.first()

    // ---------- 听书参数 ----------
    val speechRate: Flow<Float> = ds.data.map { it[speechRateKey] ?: 1.0f }
    val speechPitch: Flow<Float> = ds.data.map { it[speechPitchKey] ?: 1.0f }
    val speechVolume: Flow<Float> = ds.data.map { it[speechVolumeKey] ?: 1.0f }
    val voiceName: Flow<String?> = ds.data.map { it[voiceNameKey] }

    suspend fun setSpeechRate(rate: Float) = ds.edit { it[speechRateKey] = rate.coerceIn(0.5f, 2.5f) }
    suspend fun setSpeechPitch(pitch: Float) = ds.edit { it[speechPitchKey] = pitch.coerceIn(0.5f, 2.0f) }
    suspend fun setSpeechVolume(volume: Float) = ds.edit { it[speechVolumeKey] = volume.coerceIn(0f, 1f) }
    suspend fun setVoiceName(name: String?) = ds.edit { prefs ->
        if (name == null) prefs.remove(voiceNameKey) else prefs[voiceNameKey] = name
    }

    // ---------- 阅读排版 ----------
    val readerSettings: Flow<ReaderSettings> = ds.data.map { prefs ->
        decodeReaderSettings(prefs[readerSettingsKey])
    }

    suspend fun setReaderSettings(settings: ReaderSettings) {
        val clean = settings.sanitized()
        ds.edit { it[readerSettingsKey] = encodeReaderSettings(clean) }
    }

    // ---------- 搜索引擎 ----------
    val searchEngine: Flow<String> = ds.data.map { it[searchEngineKey] ?: "bing" }
    suspend fun setSearchEngine(id: String) = ds.edit { it[searchEngineKey] = id }

    // ---------- 缓存设置 ----------
    val wifiOnlyCache: Flow<Boolean> = ds.data.map { it[wifiOnlyKey] ?: true }
    suspend fun setWifiOnlyCache(enabled: Boolean) = ds.edit { it[wifiOnlyKey] = enabled }

    /** 仅允许 HTTPS 访问：开启后拦截所有 http 明文链接（默认关闭以兼容 http 小说站）。 */
    val httpsOnly: Flow<Boolean> = ds.data.map { it[httpsOnlyKey] ?: false }
    suspend fun setHttpsOnly(enabled: Boolean) = ds.edit { it[httpsOnlyKey] = enabled }

    // ---------- 朗读规范化 ----------
    val normalizerConfig: Flow<NormalizeConfig> = ds.data.map { prefs ->
        decodeNormalizerConfig(prefs[normalizerConfigKey])
    }

    suspend fun setNormalizerConfig(config: NormalizeConfig) {
        ds.edit { it[normalizerConfigKey] = encodeNormalizerConfig(config) }
    }

    // ---------- 旧数据迁移 ----------
    suspend fun legacyLibraryJson(): String? = ds.data.first()[legacyLibraryKey]

    suspend fun isMigrated(): Boolean = ds.data.first()[migratedKey] ?: false

    suspend fun setMigrated() {
        ds.edit { prefs ->
            prefs[migratedKey] = true
            prefs.remove(legacyLibraryKey)
        }
    }

    private fun encodeReaderSettings(s: ReaderSettings): String = JSONObject().apply {
        put("fontSize", s.fontSize.toDouble())
        put("lineHeight", s.lineHeight.toDouble())
        put("paragraphSpacing", s.paragraphSpacing.toDouble())
        put("horizontalPadding", s.horizontalPadding.toDouble())
        put("fontFamily", s.fontFamily)
        put("theme", s.theme)
        put("pageMode", s.pageMode)
        put("brightness", s.brightness.toDouble())
    }.toString()

    private fun decodeReaderSettings(json: String?): ReaderSettings {
        if (json.isNullOrBlank()) return ReaderSettings()
        return try {
            val o = JSONObject(json)
            val d = ReaderSettings()
            ReaderSettings(
                fontSize = o.optDouble("fontSize", d.fontSize.toDouble()).toFloat(),
                lineHeight = o.optDouble("lineHeight", d.lineHeight.toDouble()).toFloat(),
                paragraphSpacing = o.optDouble("paragraphSpacing", d.paragraphSpacing.toDouble()).toFloat(),
                horizontalPadding = o.optDouble("horizontalPadding", d.horizontalPadding.toDouble()).toFloat(),
                fontFamily = o.optString("fontFamily", d.fontFamily),
                theme = o.optString("theme", d.theme),
                pageMode = o.optString("pageMode", d.pageMode),
                brightness = o.optDouble("brightness", d.brightness.toDouble()).toFloat()
            ).sanitized()
        } catch (e: Exception) {
            ReaderSettings()
        }
    }

    private fun encodeNormalizerConfig(c: NormalizeConfig): String = JSONObject().apply {
        put("numberSymbols", c.numberSymbols)
        put("skipGarbage", c.skipGarbage)
        put("fixTypos", c.fixTypos)
    }.toString()

    private fun decodeNormalizerConfig(json: String?): NormalizeConfig {
        if (json.isNullOrBlank()) return NormalizeConfig()
        return try {
            val o = JSONObject(json)
            val d = NormalizeConfig()
            NormalizeConfig(
                numberSymbols = o.optBoolean("numberSymbols", d.numberSymbols),
                skipGarbage = o.optBoolean("skipGarbage", d.skipGarbage),
                fixTypos = o.optBoolean("fixTypos", d.fixTypos)
            )
        } catch (e: Exception) {
            NormalizeConfig()
        }
    }

    private fun encodeSources(sources: List<BookSource>): String {
        val arr = JSONArray()
        sources.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("type", s.type.name)
                put("url", s.url)
                put("description", s.description)
                put("enabled", s.enabled)
            })
        }
        return arr.toString()
    }

    private fun decodeSources(json: String): List<BookSource> {
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val type = SourceType.fromValue(o.optString("type", "")) ?: return@mapNotNull null
                BookSource(
                    id = o.optString("id", o.optString("url", "")),
                    name = o.optString("name", "未命名来源"),
                    type = type,
                    url = o.optString("url", ""),
                    description = o.optString("description", ""),
                    enabled = o.optBoolean("enabled", true)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
