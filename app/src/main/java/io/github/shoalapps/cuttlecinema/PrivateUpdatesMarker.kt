package io.github.shoalapps.cuttlecinema

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Does nothing. Declaring it lets Cuttle Apps see this app, without its public code naming it. */
class PrivateUpdatesMarker : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
