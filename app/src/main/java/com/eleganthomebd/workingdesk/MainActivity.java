package com.eleganthomebd.workingdesk;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;

import com.google.androidbrowserhelper.trusted.TwaLauncher;

/** App icon → (setup if needed) → Working Desk opens full-screen in Chrome (push + fingerprint keep working). */
public class MainActivity extends Activity {
    private TwaLauncher twa;
    private boolean launched;

    static boolean smsOk(Activity a) {
        return a.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
            && a.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Store.configured(this) || !smsOk(this)) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }
        Jobs.ensure(this);
        new Thread(() -> { Updater.check(getApplicationContext()); Jobs.flush(getApplicationContext(), 60000); }).start();   // update check + মিস হওয়া SMS এখনই
        if (Updater.pending(this)) { Updater.show(this); return; }
        // 🔔 Android 13+: নোটিফিকেশন অ্যাপের নামে আসার জন্য অ্যাপের নিজের অনুমতি লাগে — না থাকলে একবার চাই, তারপর ডেস্ক খোলে
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Store.p(this).getBoolean("ntf_asked", false)) {
            Store.p(this).edit().putBoolean("ntf_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
            return;
        }
        if (askBattery()) return;
        openDesk(getIntent());
    }

    /**
     * ⏰ v1.8 (15 Dec 2026): ব্যাটারি সীমা চালু থাকলে ফোন অ্যাপকে ঘুম পাড়ায় — বন্ধ না হওয়া পর্যন্ত
     * প্রতি ৬ ঘণ্টায় একবার অ্যাপ খুললে Android-এর নিজের "Allow" প্রশ্নটা আসে, তারপর ডেস্ক খোলে।
     */
    private boolean askBattery() {
        if (Sms.batteryFree(this)) return false;
        long last = Store.p(this).getLong("bat_asked", 0);
        if (System.currentTimeMillis() - last < 6 * 3600 * 1000L) return false;
        Store.p(this).edit().putLong("bat_asked", System.currentTimeMillis()).apply();
        try {
            startActivityForResult(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())), 8);
            return true;
        } catch (Exception e) { return false; }
    }

    @Override protected void onActivityResult(int code, int res, Intent data) {
        super.onActivityResult(code, res, data);
        if (code == 8) { Jobs.ensure(this); if (!launched) openDesk(getIntent()); }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 7 && !launched) { if (askBattery()) return; openDesk(getIntent()); }
    }

    /** Opens the desk — the exact page if a foysal. link brought us here. */
    private void openDesk(Intent i) {
        Uri u = i != null ? i.getData() : null;
        if (u == null || !"foysal.eleganthomebd.com".equals(u.getHost())) u = Uri.parse(Store.DESK_URL);
        if (twa != null) twa.destroy();
        twa = new TwaLauncher(this);
        twa.launch(u);
        launched = true;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Store.configured(this) && smsOk(this) && i != null && i.getData() != null) openDesk(i);
    }

    @Override protected void onRestart() {
        super.onRestart();
        if (launched) finish();   // came back from the desk → close the launcher screen
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (twa != null) twa.destroy();
    }
}
