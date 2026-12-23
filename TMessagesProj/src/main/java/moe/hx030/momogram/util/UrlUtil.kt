// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util

import android.net.Uri
import java.util.regex.Pattern
import moe.hx030.momogram.MomoConfig

object UrlUtil {
    @JvmStatic
    private val youtubeDomains = listOf("youtube.com", "youtu.be")

    @JvmStatic
    private val trackingQueryPostfixes = listOf("shid", "clid", "wtrid", "spm", "tracking_source",
        "__s", "__hssc", "__hstc", "hsCtaTracking", "msclkid", "oly_anon_id", "oly_enc_id", "rb_clickid", "s_clid", "wickedid")

    @JvmStatic
    private val trackingQueryPrefixes = listOf("utm")

    @JvmStatic
    fun cleanUrl(src: String): String {
        return cleanUrl(Uri.parse(src)).toString()
    }

    @JvmStatic
    fun cleanUrl(src: Uri): Uri {
        if (!src.scheme!!.startsWith("http")) return src
        if (youtubeDomains.contains(src.host.toString())) {
            val out = Uri.Builder().scheme("https").authority(src.host).path(src.path)
            val appendTimestamp = src.getQueryParameter("t") != null
            if (appendTimestamp) out.appendQueryParameter("t", src.getQueryParameter("t"))
            return out.build()
        }

        val appendPort = (src.port in 1..65535) && ((src.scheme == "http" && src.port != 80) || (src.scheme == "https" && src.port != 443))
        val out = Uri.Builder().scheme(src.scheme)
        if (appendPort) out.encodedAuthority("${src.host}:${src.port}")
        else out.authority(src.host)
        out.appendEncodedPath(src.path?.replaceFirst("/", "")).encodedFragment(src.encodedFragment)

        val encodedQuery = src.encodedQuery
        val blockedIndices = blockedRegexQueryIndices(encodedQuery)
        if (!encodedQuery.isNullOrEmpty()) {
            val seen = HashSet<String>()
            val segments = encodedQuery.split("&")
            for (i in segments.indices) {
                val segment = segments[i]
                val q = Uri.decode(segment.substringBefore("="))
                if (q.isEmpty() || !seen.add(q)) continue

                var block = false
                for (f in trackingQueryPrefixes) {
                    if (q.startsWith(f)) {
                        block = true
                        break
                    }
                }
                if (block) continue
                for (f in trackingQueryPostfixes) {
                    if (q.startsWith(f)) {
                        block = true
                        break
                    }
                }
                if (block) continue

                if (MomoConfig.customGetQueryBlacklistData.contains(q)) continue
                if (blockedIndices.contains(i)) continue

                out.appendQueryParameter(q, src.getQueryParameter(q))
            }
        }

        return out.build()
    }

    /**
     * Indices of query parameters matched by regex blacklist entries.
     * Rules are matched against the raw query string per parameter (ClearURLs
     * semantics): each segment is prefixed with its "&" delimiter so that
     * boundary-dependent rules like "[^a-z%0-9]adId" also match parameter
     * names at the start of the query.
     */
    @JvmStatic
    private fun blockedRegexQueryIndices(query: String?): Set<Int> {
        val blocked = HashSet<Int>()
        val patterns = MomoConfig.customGetQueryBlacklistPatterns
        if (query.isNullOrEmpty() || patterns.isEmpty()) return blocked
        var index = 0
        for (segment in query.split("&")) {
            for (pattern in patterns) {
                if (pattern.matcher("&$segment").find()) {
                    blocked.add(index)
                    break
                }
            }
            index++
        }
        return blocked
    }

    @JvmStatic
    fun stripAllQueries(src: String): String {
        return src.substring(0, src.lastIndexOf("?"))
    }
}