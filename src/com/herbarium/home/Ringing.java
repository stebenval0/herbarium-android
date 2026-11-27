package com.herbarium.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

/** A call starts ringing: with Caretaken's call rules on, the ringer goes on and loud (Do Not Disturb lifted) at once.
 *  Herbarium's screening only hears about strangers, so calls from saved people need this to be heard. */
public class Ringing extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (TelephonyManager.EXTRA_STATE_RINGING.equals(i.getStringExtra(TelephonyManager.EXTRA_STATE))) Care.keepRinging(c, true);
        NewContact.watch(c);     // (Android drops the watch when Herbarium is updated; any call puts it back)
    }
}
