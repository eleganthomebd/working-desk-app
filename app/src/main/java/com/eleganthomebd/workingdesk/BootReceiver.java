package com.eleganthomebd.workingdesk;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart / app update: guard, watchdog alarm and heartbeat start again by themselves. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Jobs.ensure(c);
        Watchdog.schedule(c, 30 * 1000L);
    }
}
