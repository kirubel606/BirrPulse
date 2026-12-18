package com.mysuperapp.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * When an SMS arrives, wait for the SMS app to write it to the inbox, then copy it.
 * Reading from the inbox (instead of the broadcast) avoids storing the same message twice.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                delay(4_000)
                if (InboxSync.sync(app, SmsStore.get(app)) > 0) updates.tryEmit(Unit)
            } catch (_: Exception) {
                // The next app launch syncs anyway.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        val updates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    }
}
