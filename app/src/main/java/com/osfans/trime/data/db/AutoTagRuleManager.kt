/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.db

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.UUID

data class AutoTagRule(
    val id: String = UUID.randomUUID().toString(),
    val tag: String,
    val regex: String = "",
    val sourcePattern: String = "",
    val enabled: Boolean = true,
)

object AutoTagRuleManager {
    private const val PREFS_NAME = "clipboard_auto_tag_rules"
    private const val KEY_RULES_JSON = "rules_json_v1"

    @Volatile
    private var appContext: Context? = null

    private val defaultRules: List<AutoTagRule> = listOf(
        AutoTagRule(
            id = "builtin_url",
            tag = "链接",
            regex = """https?://\S+|www\.[A-Za-z0-9.-]+\.[A-Za-z]{2,}\S*""",
            sourcePattern = "",
            enabled = true,
        ),
        AutoTagRule(
            id = "builtin_email",
            tag = "邮箱",
            regex = """[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""",
            sourcePattern = "",
            enabled = true,
        ),
        AutoTagRule(
            id = "builtin_phone",
            tag = "电话",
            regex = """(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)|(?<!\d)0\d{2,3}-?\d{7,8}(?!\d)""",
            sourcePattern = "",
            enabled = true,
        ),
        AutoTagRule(
            id = "builtin_long_text",
            tag = "长文本",
            regex = """[\s\S]{120,}""",
            sourcePattern = "",
            enabled = true,
        ),
        AutoTagRule(
            id = "builtin_code",
            tag = "代码",
            regex = """(?:^|\n)\s*(?:fun |class |def |import |function |const |let |var |SELECT |INSERT |UPDATE |DELETE |#include |package |public |private |<\w+[^>]*>)|[{};]\s*\n""",
            sourcePattern = "",
            enabled = true,
        ),
        AutoTagRule(
            id = "builtin_wechat",
            tag = "微信",
            regex = "",
            sourcePattern = "com.tencent.mm",
            enabled = false,
        ),
    )

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs() = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadRules(): List<AutoTagRule> {
        val raw = prefs()?.getString(KEY_RULES_JSON, null)
        if (raw.isNullOrBlank()) return defaultRules
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val tag = obj.optString("tag", "").trim()
                    if (tag.isEmpty()) continue
                    add(
                        AutoTagRule(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            tag = tag,
                            regex = obj.optString("regex", ""),
                            sourcePattern = obj.optString("sourcePattern", ""),
                            enabled = obj.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed to parse auto tag rules")
            defaultRules
        }
    }

    fun saveRules(rules: List<AutoTagRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("tag", r.tag.trim())
                    put("regex", r.regex)
                    put("sourcePattern", r.sourcePattern)
                    put("enabled", r.enabled)
                },
            )
        }
        prefs()?.edit()?.putString(KEY_RULES_JSON, arr.toString())?.apply()
    }

    fun resetDefaults(): List<AutoTagRule> {
        saveRules(defaultRules)
        return defaultRules
    }

    fun evaluate(text: String, source: String): List<String> {
        if (text.isEmpty() && source.isEmpty()) return emptyList()
        val rules = loadRules()
        val matched = LinkedHashSet<String>()
        for (rule in rules) {
            if (!rule.enabled) continue
            val tag = rule.tag.trim().removePrefix("#")
            if (tag.isEmpty()) continue
            val hasRegex = rule.regex.isNotBlank()
            val hasSource = rule.sourcePattern.isNotBlank()
            if (!hasRegex && !hasSource) continue

            val regexOk = if (!hasRegex) {
                true
            } else {
                try {
                    Regex(rule.regex, setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
                        .containsMatchIn(text)
                } catch (_: Exception) {
                    false
                }
            }

            val sourceOk = if (!hasSource) {
                true
            } else if (source.isBlank()) {
                false
            } else {
                val pat = rule.sourcePattern.trim()
                source.contains(pat, ignoreCase = true) || try {
                    Regex(pat, RegexOption.IGNORE_CASE).containsMatchIn(source)
                } catch (_: Exception) {
                    false
                }
            }

            if (regexOk && sourceOk) {
                matched.add(tag)
            }
        }
        return matched.toList()
    }
}
