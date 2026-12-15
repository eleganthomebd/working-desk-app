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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * v1.7 (22 Nov 2026): always-on SMS guard (foreground service + SMS inbox observer).
 * v1.8 (15 Dec 2026, Owner: "এপ সবসময় ফোর্স করবে জেগে থাকার জন্য" + "লক স্ক্রিনে একটা ক্লক"):
 *  • lock-screen notification = a clock (updated every minute) + a short line "শেষ SMS সার্ভারে গেছে …"
 *    (channel LOW, public on lock screen — a MIN notification is easier for the phone to kill)
 *  • the service itself pings the server every 10 min and re-checks missed SMS
 *  • swiped from recents / killed → a watchdog alarm brings it back in seconds
 */
public class GuardService extends Service {
    static final String CH = "guard_clock2";
    private static final int ID = 7;
    private static final long HB_EVERY = 10 * 60 * 1000L;
    private HandlerThread th;
    private Handler h;
    private ContentObserver obs;
    private final Runnable flushJob = () -> {
        try { Jobs.flush(getApplicationContext(), 60000); } catch (Exception ignored) { }
        show();
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            show();
            long now = System.currentTimeMillis();
            h.postDelayed(this, 60000 - (now % 60000) + 500);   // প্রতি মিনিটের শুরুতে ঘড়ি বদলায়
        }
    };
    private final Runnable beat = new Runnable() {
        @Override public void run() {
            Context c = getApplicationContext();
            try { Jobs.flush(c, 3 * 60 * 1000L); Jobs.beat(c); } catch (Exception ignored) { }
            show();
            h.postDelayed(this, HB_EVERY);
        }
    };

    /** Safe to call from anywhere; Android may refuse a background start — the watchdog/workers retry. */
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
        Notification n = build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, n);
        } catch (Exception e) {
            Watchdog.schedule(getApplicationContext(), 60 * 1000L);
            stopSelf();
            return START_NOT_STICKY;
        }
        h.removeCallbacks(tick); h.post(tick);
        h.removeCallbacks(beat); h.postDelayed(beat, 5000);
        h.post(flushJob);   // চালু হতেই মিস হওয়া SMS পাঠাই
        Watchdog.schedule(getApplicationContext(), Watchdog.EVERY);
        return START_STICKY;
    }

    /** Recents থেকে সরালে — কয়েক সেকেন্ডে আবার চালু। */
    @Override public void onTaskRemoved(Intent root) {
        Watchdog.schedule(getApplicationContext(), 3000);
        super.onTaskRemoved(root);
    }

    private void show() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(ID, build());
        } catch (Exception ignored) { }
    }

    private static String hm(long t) {
        SimpleDateFormat f = new SimpleDateFormat("h:mm a", Locale.ENGLISH);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Dhaka"));
        return f.format(new Date(t));
    }

    private Notification build() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            // v1.9 (১৫ ডিসে): LOW = "silent" — Android/HiOS silent নোটিফিকেশন লক স্ক্রিনে লুকায়। DEFAULT কিন্তু শব্দ/ভাইব্রেশন ছাড়া।
            NotificationChannel ch = new NotificationChannel(CH, "SMS পাহারা (লক স্ক্রিনের ঘড়ি)", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
            for (String old : new String[]{"guard", "guard_clock"}) {   // পুরনো চুপ চ্যানেল
                try { nm.deleteNotificationChannel(old); } catch (Exception ignored) { }
            }
        }
        long now = System.currentTimeMillis();
        long last = Store.p(this).getLong("last_srv", 0);
        String line;
        if (last <= 0) line = "লেনদেনের SMS সাথে সাথে ডেস্কে যাচ্ছে";
        else {
            long min = (now - last) / 60000;
            line = "শেষ সার্ভারে গেছে: " + hm(last) + (min >= 1 && min < 600 ? " (" + min + " মিনিট আগে)" : "");
        }
        int pend = Store.p(this).getInt("pend", 0);
        if (pend > 0) line += " · " + pend + "টা SMS বাকি";
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_desk)
         .setContentTitle("🕒 " + hm(now) + "  ·  Working Desk চালু")
         .setContentText(line)
         .setOngoing(true)
         .setOnlyAlertOnce(true)
         .setShowWhen(false)
         .setVisibility(Notification.VISIBILITY_PUBLIC)
         .setCategory(Notification.CATEGORY_SERVICE)
         .setPriority(Notification.PRIORITY_DEFAULT)
         .setSound(null)
         .setVibrate(null)
         .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    @Override public void onDestroy() {
        try { getContentResolver().unregisterContentObserver(obs); } catch (Exception ignored) { }
        if (h != null) h.removeCallbacksAndMessages(null);
        if (th != null) th.quitSafely();
        Watchdog.schedule(getApplicationContext(), 5000);   // কেউ বন্ধ করলে আবার চালু
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
