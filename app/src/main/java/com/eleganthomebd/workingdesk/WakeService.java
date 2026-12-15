package com.eleganthomebd.workingdesk;

import com.google.androidbrowserhelper.trusted.DelegationService;

/**
 * v1.8 (15 Dec 2026): every Working Desk push (Chrome hands it to this app to show under the app's name)
 * starts this service → the app wakes up, restarts the guard and sends any waiting SMS right away.
 * So when the server sees the phone gone quiet, one push is enough to wake it.
 */
public class WakeService extends DelegationService {
    @Override public void onCreate() {
        super.onCreate();
        final android.content.Context c = getApplicationContext();
        try { GuardService.start(c); Watchdog.schedule(c, Watchdog.EVERY); } catch (Exception ignored) { }
        new Thread(() -> {
            try { Jobs.flush(c, 30000); Jobs.beat(c); } catch (Exception ignored) { }
        }).start();
    }
}
