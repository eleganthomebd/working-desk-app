package com.eleganthomebd.workingdesk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

/**
 * v1.7 (22 Nov 2026, Owner: "super fast"): always-on SMS guard.
 * Tecno's battery manager froze the app, so SMS reached the server hours late.
 * A foreground service (small silent notification) keeps the app awake, and it also
 * watches the SMS inbox itself: any new SMS → sent to the server within ~2 seconds,
 * even if the SMS broadcast never reached the app.
 */
public class GuardService extends Service {
    static final String CH = "guard";
    private HandlerThread th;
    private Handler h;
    private ContentObserver obs;
    private final Runnable flushJob = () -> {
        try { Jobs.flush(getApplicationContext(), 60000); } catch (Exception ignored) { }
    };

    /** Safe to call from anywhere; Android may refuse a background start — the workers/boot retry. */
    static void start(Context c) {
        if (!Store.configured(c)) return;
        try {
            Intent i = new Intent(c, GuardService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { }
    }

    @Override public void onCreate() {
        super.onCreate();
        th = new HandlerThread("sms-guard");
        th.start();
        h = new Handler(th.getLooper());
        obs = new ContentObserver(h) {
            @Override public void onChange(boolean self, Uri uri) {
                h.removeCallbacks(flushJob);
                h.postDelayed(flushJob, 1500);   // SMS লেখা শেষ হতে দিই, তারপর পাঠাই
            }
        };
        try { getContentResolver().registerContentObserver(Uri.parse("content://sms"), true, obs); } catch (Exception ignored) { }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = note();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(7, n);
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        h.post(flushJob);   // চালু হতেই মিস হওয়া SMS পাঠাই
        return START_STICKY;
    }

    private Notification note() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "SMS পাহারা", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_desk)
         .setContentTitle("Working Desk চালু আছে")
         .setContentText("লেনদেনের SMS সাথে সাথে ডেস্কে যাচ্ছে")
         .setOngoing(true)
         .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    @Override public void onDestroy() {
        try { getContentResolver().unregisterContentObserver(obs); } catch (Exception ignored) { }
        if (th != null) th.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
