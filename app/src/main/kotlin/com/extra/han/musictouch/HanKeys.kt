package com.extra.han.musictouch

import android.content.Context
import android.os.IInterface
import dev.emassey0135.braillesense.han.IHanBrailleInputService
import dev.emassey0135.braillesense.han.IHanBrailleInputServiceCallback

/**
 * The Braille keyboard, scroll and routing keys, from the device's `han_brailleinput` service, held
 * only between [claim] and [release]. [onAnswer] is called on a binder thread and says whether the
 * key was taken; the device acts on those that are not.
 */
class HanKeys(private val context: Context, private val log: SessionLog, private val onAnswer: (Int, Int, String?) -> Boolean) {
    private var service: IHanBrailleInputService? = null
    @Volatile private var claimed = false

    private val callback = object : IHanBrailleInputServiceCallback.Stub() {
        // Once the app has left, a key is the device's: taking it would leave a dead keyboard.
        override fun onResponse(code: Int, value: Int, data: String?): Boolean = claimed && onAnswer(code, value, data)
    }

    fun claim() {
        if (claimed) return
        // The system's proxy is only usable as a binder: our own copy of the interface talks to it.
        val binder = runCatching { (context.getSystemService("han_brailleinput") as? IInterface)?.asBinder() }.getOrNull()
        if (binder == null) { log.line("keys: no Braille key service"); return }
        try {
            service = IHanBrailleInputService.Stub.asInterface(binder).also { it.registerCallback(callback) }
            claimed = true
            log.line("keys: taken")
        } catch (e: Exception) {
            log.line("keys: refused, $e")
        }
    }

    fun release() {
        claimed = false
        service?.let { s -> runCatching { s.unregisterCallback(callback) }.onFailure { log.line("keys: release, $it") } }
        service = null
    }
}
