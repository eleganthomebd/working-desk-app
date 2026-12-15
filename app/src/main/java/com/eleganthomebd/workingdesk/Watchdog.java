package com.eleganthomebd.workingdesk;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * v1.8 (15 Dec 2026): alarm clock watchdog — every 10 min (even in deep sleep / Doze) it restarts the guard,
 * sends missed SMS and pings the server. WorkManager alone was being held back by the phone for hours.
 */
public class Watchdog extends BroadcastReceiver {
    static final long EVERY = 10 * 60 * 1000L;

    static void schedule(Context c, long inMs) {
        if (!Store.configured(c)) return;
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = PendingIntent.getBroadcast(c, 41, new Intent(c, Watchdog.class).setAction("wd.WAKE"),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            long at = System.currentTimeMillis() + inMs;
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception ignored) { }
    }

    @Override public void onReceive(Context c, Intent i) {
        final Context ac = c.getApplicationContext();
        schedule(ac, EVERY);   // পরেরটা আগেই ঠিক করি
        GuardService.start(ac);
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                Jobs.flush(ac, 20000);
                if (System.currentTimeMillis() - Store.p(ac).getLong("last_srv", 0) > 9 * 60 * 1000L) Jobs.beat(ac);
            } catch (Exception ignored) { }
            pr.finish();
        }).start();
    }
}
