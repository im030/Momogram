package moe.hx030.momogram.parts

import kotlinx.coroutines.*
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ArticleViewer
import moe.hx030.momogram.transtale.TranslateDb
import moe.hx030.momogram.transtale.Translator
import moe.hx030.momogram.util.AlertUtil
import moe.hx030.momogram.util.UIUtil
import moe.hx030.momogram.util.uUpdate
import org.telegram.tgnet.tl.TL_iv
import java.lang.Runnable
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.collections.HashMap
import kotlin.collections.HashSet

fun HashSet<Any>.filterBaseTexts(): HashSet<Any> {

    var hasNext: Boolean

    do {

        hasNext = false

        HashSet(this).forEach { item ->

            when (item) {

                is TL_iv.textConcat -> {

                    remove(item)
                    addAll(item.texts)
                    hasNext = true

                }

                is TL_iv.textFixed, is TL_iv.textItalic, is TL_iv.textBold,
                is TL_iv.textUnderline, is TL_iv.textStrike, is TL_iv.textEmail,
                is TL_iv.textPhone, is TL_iv.textUrl, is TL_iv.textSubscript,
                is TL_iv.textSuperscript, is TL_iv.textMarked, is TL_iv.textSpoiler,
                is TL_iv.textAnchor -> {

                    val inner = item.text
                    if (inner is TL_iv.RichText && inner !== item) {
                        remove(item)
                        add(inner)
                        hasNext = true
                    }

                }

                is TL_iv.textEmpty, is TL_iv.textImage, is TL_iv.textMath -> {
                    remove(item)
                }

            }

        }

    } while (hasNext)

    return this

}

fun ArticleViewer.doTransLATE() {

    val status = AlertUtil.showProgress(parentActivity)

    status.show()

    val transPool = newFixedThreadPoolContext(5, "Article Trans Pool")

    val cancel = AtomicBoolean(false)

    status.setOnCancelListener {

        pages[0].adapter.trans = false
        // transMenu.setTextAndIcon(LocaleController.getString(R.string.Translate), R.drawable.ic_translate)
        cancel.set(true)
        transPool.close()

    }

    GlobalScope.launch(Dispatchers.IO) {

        val copy = HashMap(pages[0].adapter.textToBlocks)
        val array = HashSet(pages[0].adapter.textBlocks).filterBaseTexts()

        val errorCount = AtomicInteger()

        val deferreds = LinkedList<Deferred<Unit>>()

        val all = array.size
        val taskCount = AtomicInteger(array.size)

        status.uUpdate("0 / $all")

        array.forEach { item ->

            when (item) {

                is TL_iv.RichText -> getText(pages[0].adapter, null, item, item, copy[item]
                        ?: copy[item.parentRichText], 1000, true).takeIf { it.isNotBlank() }?.toString()
                is String -> item
                else -> null

            }?.also { str ->
                deferreds.add(async(transPool) {

                    if (TranslateDb.currentTarget()?.contains(str) == true || translatedTexts[TranslateDb.currentTargetLocale()]?.contains(str) == true) {

                        status.uUpdate("${all - taskCount.get()} / $all")

                        if (taskCount.decrementAndGet() % 10 == 0) UIUtil.runOnUIThread(Runnable {

                            updatePaintSize()

                        })

                        return@async

                    }

                    runCatching {

                        if (cancel.get()) return@async

                        Translator.translate(str)

                        status.uUpdate((all - taskCount.get()).toString() + " / " + all)

                        if (taskCount.decrementAndGet() % 10 == 0) UIUtil.runOnUIThread(Runnable {

                            updatePaintSize()

                        })

                    }.onFailure {

                        if (cancel.get()) return@async

                        if (errorCount.incrementAndGet() > 3) {

                            cancel.set(true)

                            UIUtil.runOnUIThread(Runnable {

                                cancel.set(true)
                                status.dismiss()
                                updatePaintSize()
                                pages[0].adapter.trans = false
                                // transMenu.setTextAndIcon(LocaleController.getString(R.string.Translate), R.drawable.ic_translate)

                                AlertUtil.showTransFailedDialog(parentActivity, it is UnsupportedOperationException, it.message
                                        ?: it.javaClass.simpleName, null, Runnable {
                                    doTransLATE()
                                })

                            })

                        }

                    }

                })

            }.also {

                if (it == null) taskCount.decrementAndGet()

            }
        }

        deferreds.awaitAll()
        transPool.cancel()

        if (!cancel.get()) UIUtil.runOnUIThread {
            pages[0].adapter.trans = true
            updatePaintSize()
            status.dismiss()

        }

    }


}