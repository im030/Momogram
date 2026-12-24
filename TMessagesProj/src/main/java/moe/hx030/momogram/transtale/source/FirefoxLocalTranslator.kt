// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.transtale.source

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import dev.davidv.translator.ErrorType
import dev.davidv.translator.ITranslationCallback
import dev.davidv.translator.ITranslationService
import dev.davidv.translator.TranslationError
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.hx030.momogram.transtale.Translator
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.LaunchActivity

/**
 * Binds the AIDL service of the external local-translation app (dev.davidv.translator) and
 * translates through it.
 *
 * The service can die at any time: in-flight translations are failed in
 * [ServiceConnection.onServiceDisconnected] so callers never hang, and the connection is
 * re-bound automatically afterwards.
 */
object FirefoxLocalTranslator : Translator {

    private const val TAG = "TranslatorClient"

    /** The package name of the app providing the translation service. */
    private const val SERVICE_APP_PACKAGE = "dev.davidv.translator"
    private const val SERVICE_ACTION = "dev.davidv.translator.ITranslationService"

    @Volatile
    private var translationService: ITranslationService? = null

    private val isBound = AtomicBoolean(false)
    private val sync = Mutex()

    /** The continuation waiting in [awaitBindService]; resumed by [ServiceConnection.onServiceConnected]. */
    @Volatile
    private var pendingBind: CancellableContinuation<IBinder>? = null

    /** In-flight translations, failed by [ServiceConnection.onServiceDisconnected]. */
    private val pendingTranslations = Collections.synchronizedList(mutableListOf<PendingTranslation>())

    private class PendingTranslation(val cont: CancellableContinuation<String>) {
        /**
         * Set exactly once per translation, so the result, the error, the disconnect and the
         * cancellation can never race on resuming the continuation.
         */
        val done = AtomicBoolean(false)
    }

    override suspend fun doTranslate(from: String, to: String, query: String): String {
        val svc = ensureService()

        return suspendCancellableCoroutine { cont ->
            val pending = PendingTranslation(cont)
            pendingTranslations.add(pending)
            cont.invokeOnCancellation {
                pendingTranslations.remove(pending)
                pending.done.set(true)
            }

            val callback = object : ITranslationCallback.Stub() {
                override fun onTranslationResult(translatedText: String) {
                    complete(pending) { cont.resume(translatedText) }
                }

                override fun onTranslationError(error: TranslationError) {
                    Log.e(TAG, "ff err: ${error.type} ${error.language} ${error.message}")
                    complete(pending) { cont.resumeWithException(RuntimeException(describeError(error))) }
                }
            }

            try {
                svc.translate(query, from, to, callback)
            } catch (e: RemoteException) {
                // The service died between the bind check and the call.
                complete(pending) { cont.resumeWithException(e) }
            }
        }
    }

    private suspend fun ensureService(): ITranslationService {
        translationService?.let { return it }
        bind(true)
        return translationService
            ?: throw RuntimeException(LocaleController.getString(R.string.FirefoxAidlSvcFailed))
    }

    /** Resolves [pending] exactly once: resumes it and drops it from [pendingTranslations]. */
    private fun complete(pending: PendingTranslation, action: () -> Unit) {
        if (pending.done.compareAndSet(false, true)) {
            pendingTranslations.remove(pending)
            action()
        }
    }

    private fun describeError(error: TranslationError): String {
        val typeName = ErrorEnum.from(error.type.toInt())?.name ?: "ErrorType(${error.type})"
        val message = error.message?.takeUnless { it == "null" || it.isBlank() }
        return if (message != null) "$typeName - $message" else typeName
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            Log.d(TAG, "Service connected")
            val svc = ITranslationService.Stub.asInterface(service)
            translationService = svc
            isBound.set(true)
            pendingBind?.let { cont ->
                pendingBind = null
                if (!cont.isCancelled) cont.resume(svc.asBinder())
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.d(TAG, "Service disconnected, attempting to rebind.")
            translationService = null
            isBound.set(false)

            // Fail in-flight translations so callers don't hang on a dead service.
            val stale = synchronized(pendingTranslations) { pendingTranslations.toList() }
            for (pending in stale) {
                complete(pending) {
                    pending.cont.resumeWithException(
                        RuntimeException(LocaleController.getString(R.string.FirefoxAidlSvcFailed))
                    )
                }
            }

            AndroidUtilities.runOnUIThread({
                CoroutineScope(Dispatchers.IO).launch {
                    bind(false)
                }
            }, 500)
        }
    }

    /**
     * Binds to the translation service. With [block] set, waits until the connection is up;
     * afterwards the service is available through [translationService].
     */
    suspend fun bind(block: Boolean) {
        sync.withLock {
            // Re-check inside the lock: concurrent callers must not both bind.
            if (isBound.get()) return
            val intent = Intent(SERVICE_ACTION).setPackage(SERVICE_APP_PACKAGE)
            try {
                val context = LaunchActivity.instance?.applicationContext
                    ?: ApplicationLoader.applicationContext
                if (block) {
                    context.awaitBindService(intent, Context.BIND_AUTO_CREATE)
                } else if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                    Log.w(TAG, "bindService returned false; is the translator app installed?")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind to the translation service.", e)
                if (block) {
                    throw RuntimeException(LocaleController.getString(R.string.FirefoxAidlSvcFailed), e)
                }
            }
        }
    }

    fun unbind() {
        if (isBound.get()) {
            val context = LaunchActivity.instance?.applicationContext
                ?: ApplicationLoader.applicationContext
            context.unbindService(connection)
            isBound.set(false)
            translationService = null
            // Do not leave a blocked awaitBindService continuation suspended forever.
            pendingBind?.cancel()
            pendingBind = null
        }
    }

    /**
     * Binds and suspends until [ServiceConnection.onServiceConnected] resumes the continuation.
     * (Previously the continuation was only resumed when bindService returned false, so a
     * successful bind hung forever.)
     */
    suspend fun Context.awaitBindService(intent: Intent, flags: Int = Context.BIND_AUTO_CREATE): IBinder =
        suspendCancellableCoroutine { cont ->
            if (!bindService(intent, connection, flags)) {
                cont.resumeWithException(IllegalStateException("bindService returned false"))
                return@suspendCancellableCoroutine
            }
            pendingBind = cont
            // Unbind automatically if the coroutine is cancelled
            cont.invokeOnCancellation {
                pendingBind = null
                unbindService(connection)
            }
        }

    enum class ErrorEnum(val value: Int) {
        COULD_NOT_DETECT_LANGUAGE(ErrorType.COULD_NOT_DETECT_LANGUAGE.toInt()),
        DETECTED_BUT_UNAVAILABLE(ErrorType.DETECTED_BUT_UNAVAILABLE.toInt()),
        UNEXPECTED(ErrorType.UNEXPECTED.toInt());

        companion object {
            fun from(value: Int): ErrorEnum? =
                values().find { it.value == value }
        }
    }

}