// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util

import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog

import java.net.HttpURLConnection
import java.net.URL
import java.util.TreeSet

/**
 * Fetches a global URL ruleset in the ClearURLs minified format
 * ({"providers": { "<name>": { "rules": [...], "referralMarketing": [...] } }})
 * and extracts query-parameter rules (plain names and regexes) into a sorted,
 * deduplicated list, ready to replace the custom GET-query blacklist.
 */
object UrlRulesSync {
    const val DEFAULT_RULES_URL = "https://rules2.clearurls.xyz/data.minify.json"

    fun interface Result {
        fun onResult(rules: ArrayList<String>, error: String)
    }

    @JvmStatic
    fun fetch(url: String, result: Result) {
        Thread {
            var rules: ArrayList<String>? = null
            var error: String? = null
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/json")
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                rules = parseRules(text)
            } catch (e: Exception) {
                FileLog.e(e)
                error = e.message ?: ""
            }
            val fRules = rules ?: arrayListOf()
            val fError = error ?: ""
            AndroidUtilities.runOnUIThread { result.onResult(fRules, fError) }
        }.start()
    }

    private fun parseRules(json: String): ArrayList<String> {
        val result = TreeSet<String>()
        val providers = JSONObject(json).optJSONObject("providers") ?: return ArrayList()
        for (key in providers.keys()) {
            val provider = providers.optJSONObject(key) ?: continue
            for (field in arrayOf("rules", "referralMarketing")) {
                val arr = provider.optJSONArray(field) ?: continue
                for (i in 0 until arr.length()) {
                    val rule = arr.optString(i).trim()
                    if (rule.isNotEmpty()) {
                        result.add(rule)
                    }
                }
            }
        }
        return ArrayList(result)
    }
}
