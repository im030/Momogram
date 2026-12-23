// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util

import android.net.Uri
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import java.util.regex.Pattern

import org.telegram.tgnet.TLRPC

import moe.hx030.momogram.MomoConfig

class RedirectRule(
    val id: String,
    val fromHosts: List<String>,
    val toHost: String,
    val onOpen: Boolean,
    val onSendText: Boolean,
    val onSendEntity: Boolean,
    val onCopy: Boolean,
    val onForwardNoQuote: Boolean,
    val enabled: Boolean,
    val builtin: Boolean
)

object UrlRedirector {

    const val CONTEXT_OPEN = 0
    const val CONTEXT_SEND_TEXT = 1
    const val CONTEXT_SEND_ENTITY = 2
    const val CONTEXT_COPY = 3
    const val CONTEXT_FORWARD_NOQUOTE = 4

    // Built-in rule template: fixed hosts/target; modes/enabled come from persisted config (builtinRule()).
    // Not persisted itself, not editable in hosts, not deletable. Forces https like the old branch did.
    @JvmField
    val BUILTIN_TWITTER_RULE = RedirectRule(
        "__builtin_twitter_x",
        listOf("x.com", "twitter.com", "vxtwitter.com", "fxtwitter.com", "fixupx.com", "fixvx.com"),
        "twitter.com",
        true, true, true, true, true, true, true
    )

    private val URL_PATTERN: Pattern = Pattern.compile("https?://[^\\s<>\"`]+", Pattern.CASE_INSENSITIVE)

    private class TextEdit(val start: Int, val end: Int, val replacement: String)

    private class EntityRewrite(val entity: TLRPC.TL_messageEntityUrl, val newUrl: String, val originalLength: Int)

    @JvmStatic
    fun enabled(): Boolean {
        return MomoConfig.patchAndCleanupLinks.Bool()
    }

    @JvmStatic
    fun allRules(): List<RedirectRule> {
        val list = ArrayList<RedirectRule>()
        list.add(builtinRule())
        list.addAll(MomoConfig.redirectorRulesData)
        return list
    }

    // Effective built-in rule: fixed hosts/target, modes/enabled read from persisted config.
    @JvmStatic
    fun builtinRule(): RedirectRule {
        return RedirectRule(
            BUILTIN_TWITTER_RULE.id,
            BUILTIN_TWITTER_RULE.fromHosts,
            BUILTIN_TWITTER_RULE.toHost,
            MomoConfig.builtinRedirectorOnOpen.Bool(),
            MomoConfig.builtinRedirectorOnSendText.Bool(),
            MomoConfig.builtinRedirectorOnSendEntity.Bool(),
            MomoConfig.builtinRedirectorOnCopy.Bool(),
            MomoConfig.builtinRedirectorOnForwardNoQuote.Bool(),
            MomoConfig.builtinRedirectorEnabled.Bool(),
            true
        )
    }

    private fun matches(rule: RedirectRule, host: String, context: Int): Boolean {
        if (!rule.enabled) return false
        val applicable = when (context) {
            CONTEXT_OPEN -> rule.onOpen
            CONTEXT_SEND_TEXT -> rule.onSendText
            CONTEXT_SEND_ENTITY -> rule.onSendEntity
            CONTEXT_COPY -> rule.onCopy
            CONTEXT_FORWARD_NOQUOTE -> rule.onForwardNoQuote
            else -> rule.onSendEntity
        }
        if (!applicable) return false
        for (h in rule.fromHosts) {
            if (h.equals(host, ignoreCase = true)) return true
        }
        return false
    }

    private fun findRule(host: String?, context: Int): RedirectRule? {
        if (!enabled() || host == null) return null
        for (rule in allRules()) {
            if (matches(rule, host, context)) return rule
        }
        return null
    }

    // All redirector output is forced to https, path/query/fragment preserved.
    private fun buildRedirected(src: Uri, rule: RedirectRule): Uri {
        return Uri.Builder()
            .scheme("https")
            .authority(rule.toHost)
            .path(src.path)
            .query(src.query)
            .fragment(src.fragment)
            .build()
    }

    private fun redirectUrlString(url: String?, context: Int): String? {
        if (url == null) return null
        val uri = try {
            Uri.parse(url)
        } catch (e: Exception) {
            return null
        }
        val rule = findRule(uri.host, context) ?: return null
        return buildRedirected(uri, rule).toString()
    }

    // ---- open path ----

    @JvmStatic
    fun redirectUri(uri: Uri): Uri {
        val rule = findRule(uri.host, CONTEXT_OPEN) ?: return uri
        return buildRedirected(uri, rule)
    }

    // ---- send path: rewrite http(s) links found inside message text (pasted / typed) ----

    @JvmStatic
    fun redirectSendText(text: CharSequence): CharSequence {
        if (text == null || !enabled()) return text
        val s = text.toString()
        val matcher = URL_PATTERN.matcher(s)
        val edits = ArrayList<TextEdit>()
        while (matcher.find()) {
            val match = matcher.group()
            val newUrl = redirectUrlString(match, CONTEXT_SEND_TEXT) ?: continue
            if (newUrl != match) edits.add(TextEdit(matcher.start(), matcher.end(), newUrl))
        }
        if (edits.isEmpty()) return text

        if (text is SpannableStringBuilder) {
            // mutate in place so spans stay attached and callers see the change
            for (i in edits.indices.reversed()) {
                val e = edits[i]
                text.replace(e.start, e.end, e.replacement)
            }
            return text
        }

        val ssb = SpannableStringBuilder()
        ssb.append(s)
        if (text is Spannable) {
            val spans = text.getSpans(0, s.length, Spanned::class.java)
            for (sp in spans) {
                ssb.setSpan(sp, text.getSpanStart(sp), text.getSpanEnd(sp), text.getSpanFlags(sp))
            }
        }
        for (i in edits.indices.reversed()) {
            val e = edits[i]
            ssb.replace(e.start, e.end, e.replacement)
        }
        return ssb
    }

    // ---- send path: rewrite entity urls (manual entity creation + residual url entities) ----

    @JvmStatic
    fun redirectEntities(message: Array<CharSequence>, entities: ArrayList<TLRPC.MessageEntity>) {
        if (!enabled() || message == null || message[0] == null || entities == null || entities.isEmpty()) return
        message[0] = rewriteEntities(message[0], entities, CONTEXT_SEND_ENTITY)
    }

    // Rewrites entity urls inside text + entities. Entities are mutated in place
    // (url/offset/length); returns the replaced text, or the same object when no
    // url-entity rewrite happened (text-url entity.url edits may still apply).
    private fun rewriteEntities(text: CharSequence, entities: ArrayList<TLRPC.MessageEntity>, context: Int): CharSequence {
        // 1) text-url entities: rewrite entity.url only, the anchor display text stays untouched
        for (entity in entities) {
            if (entity is TLRPC.TL_messageEntityTextUrl) {
                val newUrl = redirectUrlString(entity.url, context)
                if (newUrl != null) entity.url = newUrl
            }
        }

        // 2) url entities: rewrite entity.url AND the text range so display stays consistent
        val rewrites = ArrayList<EntityRewrite>()
        for (entity in entities) {
            if (entity is TLRPC.TL_messageEntityUrl) {
                val newUrl = redirectUrlString(entity.url, context)
                if (newUrl != null && newUrl != entity.url) {
                    rewrites.add(EntityRewrite(entity, newUrl, entity.length))
                }
            }
        }
        if (rewrites.isEmpty()) return text

        rewrites.sortBy { it.entity.offset }

        // apply text replacements left-to-right, tracking the cumulative length shift
        var result: CharSequence = text
        var shift = 0
        for (r in rewrites) {
            val start = r.entity.offset + shift
            val end = start + r.originalLength
            if (result is SpannableStringBuilder) {
                result.replace(start, end, r.newUrl)
            } else {
                val sb = StringBuilder(result.length + 8)
                sb.append(result, 0, start)
                sb.append(r.newUrl)
                sb.append(result, end, result.length)
                result = sb
            }
            shift += r.newUrl.length - r.originalLength
            r.entity.url = r.newUrl
            r.entity.length = r.newUrl.length
        }

        // shift every entity offset by the deltas of all rewrites that end before it
        val origOffsets = IntArray(entities.size) { entities[it].offset }
        for (i in entities.indices) {
            val e = entities[i]
            val orig = origOffsets[i]
            var delta = 0
            for (r in rewrites) {
                if (r.entity.offset + r.originalLength <= orig) {
                    delta += r.newUrl.length - r.originalLength
                }
            }
            e.offset = orig + delta
        }
        return result
    }

    // ---- copy path: redirect a standalone url string (no entities involved) ----

    @JvmStatic
    fun redirectUrl(url: String?): String? {
        if (url == null) return null
        return redirectUrlString(url, CONTEXT_COPY)
    }

    // True when any url in text or entities would be redirected in the given context.
    @JvmStatic
    fun needsRedirect(text: String?, entities: ArrayList<TLRPC.MessageEntity>?, context: Int): Boolean {
        if (!enabled()) return false
        if (text != null) {
            val matcher = URL_PATTERN.matcher(text)
            while (matcher.find()) {
                if (redirectUrlString(matcher.group(), context) != null) return true
            }
        }
        if (entities != null) {
            for (entity in entities) {
                if (entity is TLRPC.TL_messageEntityTextUrl || entity is TLRPC.TL_messageEntityUrl) {
                    if (redirectUrlString(entity.url, context) != null) return true
                }
            }
        }
        return false
    }

    // ---- forward-no-quote path: rewrite a standalone text + entities pair ----
    // Entities are mutated in place (url/offset/length). Returns the new text, or null
    // when the text itself is unchanged (entity.url edits may still have been applied).

    @JvmStatic
    fun redirectStandalone(text: String, entities: ArrayList<TLRPC.MessageEntity>?, context: Int): String? {
        if (!enabled() || text == null) return null
        val result = rewriteEntities(text, entities ?: ArrayList(), context)
        return if (result !== text) result.toString() else null
    }

    // ---- normalization helper for user input (hosts) ----

    @JvmStatic
    fun normalizeHost(input: String?): String? {
        if (input == null) return null
        var host = input.trim().lowercase()
        val schemeIndex = host.indexOf("://")
        if (schemeIndex >= 0) host = host.substring(schemeIndex + 3)
        val slashIndex = host.indexOf('/')
        if (slashIndex >= 0) host = host.substring(0, slashIndex)
        return host.trim().takeIf { it.isNotEmpty() }
    }
}