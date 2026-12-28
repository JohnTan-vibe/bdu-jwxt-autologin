package com.jwxt.express.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Pure-JVM JSON codec and immutable mutation helpers for [AppConfig].
 * Uses built-in `org.json` with zero external serialization dependencies.
 */
object ConfigCodec {
    const val SCHEMA_VERSION = 2

    private const val KEY_VERSION = "version"
    private const val KEY_ENTRY_URL = "entryUrl"
    private const val KEY_AUTO_LOGIN_ENABLED = "autoLoginEnabled"
    private const val KEY_PASSWORD_GROUPS = "passwordGroups"
    private const val KEY_AUTO_ENTER_TARGET = "autoEnterTarget"
    private const val KEY_AUTO_DISMISS_POPUPS = "autoDismissPopups"

    private const val KEY_ID = "id"
    private const val KEY_NAME = "name"
    private const val KEY_USERNAME = "username"
    private const val KEY_PASSWORD = "password"
    private const val KEY_USERNAME_SELECTOR = "usernameSelector"
    private const val KEY_PASSWORD_SELECTOR = "passwordSelector"
    private const val KEY_SUBMIT_SELECTOR = "submitSelector"

    fun encode(config: AppConfig): String {
        val groupsArray = JSONArray()
        for (group in config.passwordGroups) {
            val groupObj = JSONObject().apply {
                put(KEY_ID, group.id.ifBlank { UUID.randomUUID().toString() })
                put(KEY_NAME, group.name)
                put(KEY_USERNAME, group.username)
                put(KEY_PASSWORD, group.password)
                put(KEY_USERNAME_SELECTOR, group.usernameSelector)
                put(KEY_PASSWORD_SELECTOR, group.passwordSelector)
                put(KEY_SUBMIT_SELECTOR, group.submitSelector)
            }
            groupsArray.put(groupObj)
        }

        return JSONObject().apply {
            put(KEY_VERSION, SCHEMA_VERSION)
            put(KEY_ENTRY_URL, config.entryUrl)
            put(KEY_AUTO_LOGIN_ENABLED, config.autoLoginEnabled)
            put(KEY_PASSWORD_GROUPS, groupsArray)
            put(KEY_AUTO_ENTER_TARGET, config.autoEnterTarget.trim())
            put(KEY_AUTO_DISMISS_POPUPS, config.autoDismissPopups)
        }.toString()
    }

    /**
     * Decodes a persisted JSON payload into [AppConfig].
     * Never throws on corrupted, truncated, or partial JSON; returns safe defaults instead.
     */
    fun decode(rawJson: String?): AppConfig {
        if (rawJson.isNullOrBlank()) return AppConfig()

        return try {
            val root = JSONObject(rawJson)
            val schemaVersion = root.optInt(KEY_VERSION, 1)
            val rawUrl = root.safeString(KEY_ENTRY_URL, "")
            val normalizedUrl = AppConfig.normalizeEntryUrl(rawUrl) ?: ""
            val autoLoginEnabled = root.safeBoolean(KEY_AUTO_LOGIN_ENABLED, true)
            val rawAutoEnterTarget = root.safeString(KEY_AUTO_ENTER_TARGET, "").trim()
            val autoEnterTarget = if (schemaVersion < 2 && rawAutoEnterTarget.isEmpty()) {
                AppConfig.DEFAULT_AUTO_ENTER_TARGET
            } else {
                rawAutoEnterTarget
            }
            val autoDismissPopups = root.safeBoolean(KEY_AUTO_DISMISS_POPUPS, true)

            val groups = mutableListOf<PasswordGroup>()
            val groupsArray = root.optJSONArray(KEY_PASSWORD_GROUPS)
            if (groupsArray != null) {
                for (i in 0 until groupsArray.length()) {
                    val item = groupsArray.optJSONObject(i) ?: continue
                    if (!item.has(KEY_PASSWORD) || item.isNull(KEY_PASSWORD)) continue

                    val id = item.safeString(KEY_ID, "").ifBlank { UUID.randomUUID().toString() }
                    val name = item.safeString(KEY_NAME, "").ifBlank { "第${groups.size + 1}层" }
                    val username = item.safeString(KEY_USERNAME, "")
                    val password = item.safeString(KEY_PASSWORD, "")
                    val usernameSelector = item.safeString(KEY_USERNAME_SELECTOR, "")
                    val passwordSelector = item.safeString(KEY_PASSWORD_SELECTOR, "")
                    val submitSelector = item.safeString(KEY_SUBMIT_SELECTOR, "")

                    groups.add(
                        PasswordGroup(
                            id = id,
                            name = name,
                            username = username,
                            password = password,
                            usernameSelector = usernameSelector,
                            passwordSelector = passwordSelector,
                            submitSelector = submitSelector,
                        ),
                    )
                }
            }

            AppConfig(
                entryUrl = normalizedUrl,
                autoLoginEnabled = autoLoginEnabled,
                passwordGroups = groups,
                autoEnterTarget = autoEnterTarget,
                autoDismissPopups = autoDismissPopups,
            )
        } catch (_: Exception) {
            AppConfig()
        }
    }

    fun addGroup(config: AppConfig, group: PasswordGroup): AppConfig =
        config.copy(passwordGroups = config.passwordGroups + group)

    fun updateGroup(config: AppConfig, group: PasswordGroup): AppConfig {
        val index = config.passwordGroups.indexOfFirst { it.id == group.id }
        if (index < 0) return config
        val updated = config.passwordGroups.toMutableList().apply { set(index, group) }
        return config.copy(passwordGroups = updated)
    }

    fun deleteGroup(config: AppConfig, groupId: String): AppConfig {
        val filtered = config.passwordGroups.filterNot { it.id == groupId }
        return if (filtered.size == config.passwordGroups.size) {
            config
        } else {
            config.copy(passwordGroups = filtered)
        }
    }

    fun moveGroupUp(config: AppConfig, groupId: String): AppConfig {
        val index = config.passwordGroups.indexOfFirst { it.id == groupId }
        if (index <= 0) return config
        val mutable = config.passwordGroups.toMutableList()
        val temp = mutable[index - 1]
        mutable[index - 1] = mutable[index]
        mutable[index] = temp
        return config.copy(passwordGroups = mutable)
    }

    fun moveGroupDown(config: AppConfig, groupId: String): AppConfig {
        val index = config.passwordGroups.indexOfFirst { it.id == groupId }
        if (index < 0 || index >= config.passwordGroups.lastIndex) return config
        val mutable = config.passwordGroups.toMutableList()
        val temp = mutable[index + 1]
        mutable[index + 1] = mutable[index]
        mutable[index] = temp
        return config.copy(passwordGroups = mutable)
    }

    private fun JSONObject.safeBoolean(key: String, default: Boolean): Boolean {
        if (!has(key) || isNull(key)) return default
        return when (val raw = opt(key)) {
            is Boolean -> raw
            else -> default
        }
    }

    private fun JSONObject.safeString(key: String, default: String = ""): String {
        if (!has(key) || isNull(key)) return default
        return when (val value = opt(key)) {
            is String -> value
            null, JSONObject.NULL -> default
            else -> value.toString()
        }
    }
}

/**
 * Local-only SharedPreferences repository for [AppConfig].
 * Zero network calls and zero telemetry.
 */
class ConfigRepository(
    private val readRaw: () -> String?,
    private val writeRaw: (String) -> Unit,
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private constructor(prefs: android.content.SharedPreferences) : this(
        readRaw = { prefs.getString(KEY_CONFIG_JSON, null) },
        writeRaw = { encoded -> prefs.edit().putString(KEY_CONFIG_JSON, encoded).apply() },
    )

    fun load(): AppConfig = ConfigCodec.decode(readRaw())

    fun save(config: AppConfig) {
        val sanitizedUrl = AppConfig.normalizeEntryUrl(config.entryUrl) ?: ""
        writeRaw(
            ConfigCodec.encode(
                config.copy(
                    entryUrl = sanitizedUrl,
                    autoEnterTarget = config.autoEnterTarget.trim(),
                ),
            ),
        )
    }

    /**
     * Validates and normalizes [rawUrl], then persists it.
     * Returns `null` without modifying stored config when [rawUrl] is invalid or uses a disallowed scheme.
     */
    fun updateEntryUrl(rawUrl: String): AppConfig? {
        val normalized = AppConfig.normalizeEntryUrl(rawUrl) ?: return null
        val updated = load().copy(entryUrl = normalized)
        save(updated)
        return updated
    }

    fun setAutoLoginEnabled(enabled: Boolean): AppConfig {
        val updated = load().copy(autoLoginEnabled = enabled)
        save(updated)
        return updated
    }

    fun setAutoDismissPopups(enabled: Boolean): AppConfig {
        val updated = load().copy(autoDismissPopups = enabled)
        save(updated)
        return updated
    }

    fun addGroup(group: PasswordGroup): AppConfig {
        val updated = ConfigCodec.addGroup(load(), group)
        save(updated)
        return updated
    }

    fun updateGroup(group: PasswordGroup): AppConfig {
        val updated = ConfigCodec.updateGroup(load(), group)
        save(updated)
        return updated
    }

    fun deleteGroup(groupId: String): AppConfig {
        val updated = ConfigCodec.deleteGroup(load(), groupId)
        save(updated)
        return updated
    }

    fun moveGroupUp(groupId: String): AppConfig {
        val updated = ConfigCodec.moveGroupUp(load(), groupId)
        save(updated)
        return updated
    }

    fun moveGroupDown(groupId: String): AppConfig {
        val updated = ConfigCodec.moveGroupDown(load(), groupId)
        save(updated)
        return updated
    }

    companion object {
        const val PREFS_NAME = "jwxt_autologin_prefs"
        const val KEY_CONFIG_JSON = "config_json"
    }
}
