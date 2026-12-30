package moe.hx030.momogram.transtale.source

import kotlinx.coroutines.InternalCoroutinesApi
import org.telegram.messenger.FileLog
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.TLRPC.TL_error
import org.telegram.tlgen.TLGen_messages_TranslatedText
import org.telegram.tlgen.TLMethod_messages_translateText
import moe.hx030.momogram.MomoConfig
import moe.hx030.momogram.transtale.Translator
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

object TelegramAPITranslator : Translator {

//    val targetLanguages = listOf("DE", "EN", "ES", "FR", "IT", "JA", "NL", "PL", "PT", "RU", "ZH")

    @OptIn(InternalCoroutinesApi::class)
    override suspend fun doTranslate(from: String, to: String, query: String): String {

        return suspendCoroutine {
            val req = TLMethod_messages_translateText()
            req.peer = null
            req.flags = req.flags or 2
            req.text.add(TLRPC.TL_textWithEntities().apply {
                text = query
            })
            req.to_lang = to

            try {
                ConnectionsManager.getInstance(UserConfig.selectedAccount).sendRequest(req) { res: TLObject?, err: TL_error? ->
                    if (res is TLGen_messages_TranslatedText && res.result.isNotEmpty()) {
                        val result = Translator.maybeStripCOT(res.result[0].text)
                        it.resume(result ?: res.result[0].text)
                    } else {
                        FileLog.e(err?.text)
                        it.resumeWithException(RuntimeException("Failed to translate by Telegram API"))
                    }
                }
            } catch (e: Exception) {
                FileLog.e(e)
                it.resumeWithException(e)
            }
        }
    }
}
