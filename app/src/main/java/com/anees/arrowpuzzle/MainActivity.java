package com.anees.arrowpuzzle;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

import java.util.Calendar;

public class MainActivity extends Activity {

    // AdMob Rewarded unit. TEST ID for now — replace with the real Arrow Puzzle
    // rewarded unit ID (ca-app-pub-4167860509730809/...) when the user sends it.
    private static final String REWARDED_ID = "ca-app-pub-3940256099942544/5224354917";
    // AdMob Interstitial unit (shown after every 3rd level win). TEST ID for
    // now — replace with the real Arrow Puzzle interstitial unit ID later.
    private static final String INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712";

    // ---------- Daily reminders (local notifications, no server) ----------
    private static final String CHANNEL_ID = "arrow_puzzle_reminders";
    private static final int REMINDER_REQ = 1001;
    private static final int NOTIF_ID = 2001;
    private static final int REQ_NOTIFICATIONS = 3001;
    // One different sentence every day (day-of-year picks the line).
    private static final String[] REMINDER_LINES = {
        "Aaj ka Daily Puzzle tayyar hai — khelo aur streak banao!",
        "Arrows wait kar rahe hain — ek level aur clear karo!",
        "Dimagh ki exercise ka waqt — Arrow Puzzle khelo!",
        "Kal se behtar score banao — aaj ki baari hai!",
        "3 hearts, 3 hints — kya aaj level clear hoga?",
        "Thoda break lo, thoda puzzle khelo!",
        "Naya level, naye arrows — challenge tayyar hai!",
        "Apna best score todo — aaj hi khelo!",
        "Arrow Puzzle miss ho raha hai — wapas aao!",
        "Daily Puzzle khatam hone se pehle khelo!",
        "Zehen tez karo — ek puzzle, ek jeet!",
        "Aaj ka challenge: level clear karo, stars jeeto!"
    };

    private WebView webView;
    private RewardedAd rewardedAd;
    private InterstitialAd interstitialAd;
    private boolean pendingShowRewarded = false;
    private boolean rewardEarned = false;
    private long lastBackPress = 0;

    // ---------- Back button: WebView history first, then double-back to exit ----------
    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) { webView.goBack(); return; }
        if (webView == null) { super.onBackPressed(); return; }
        webView.evaluateJavascript("window.onAndroidBack&&window.onAndroidBack()", value -> runOnUiThread(() -> {
            if ("true".equals(value)) return; // page handled it
            long now = System.currentTimeMillis();
            if (now - lastBackPress < 2000) {
                finish();
            } else {
                lastBackPress = now;
                Toast.makeText(MainActivity.this, "Press back again to exit", Toast.LENGTH_SHORT).show();
            }
        }));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0D1220"));
        root.setFitsSystemWindows(true);

        webView = new WebView(this);
        webView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // localStorage = level progress save
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        webView.setWebViewClient(new WebViewClient());
        webView.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        webView.addJavascriptInterface(new Bridge(), "Android");
        webView.loadUrl("file:///android_asset/index.html");
        root.addView(webView);

        setContentView(root);

        MobileAds.initialize(this, status -> {});
        loadRewarded();
        loadInterstitial();

        // Daily reminder at 10:00 AM local, always on.
        createNotificationChannel();
        scheduleDailyReminder(this);
        requestNotificationPermission();
    }

    // ---------- JS bridge ----------
    private class Bridge {
        @JavascriptInterface
        public void showRewardedAd() { runOnUiThread(MainActivity.this::showRewardedAd); }

        @JavascriptInterface
        public void showInterstitial() { runOnUiThread(MainActivity.this::showInterstitial); }
    }

    private void callJsReward(boolean ok, String reason) {
        // The reason is embedded in a JS string literal, so strip quotes,
        // backslashes and newlines — a raw AdMob error message could break the call.
        String safe = reason == null ? "" : reason.replace("\\", "").replace("'", "").replace("\"", "").replace("\n", " ").replace("\r", " ");
        runOnUiThread(() -> webView.evaluateJavascript(
                "window.onRewardResult && window.onRewardResult(" + ok + ",'" + safe + "')", null));
    }

    // ---------- Rewarded ----------
    private void loadRewarded() {
        RewardedAd.load(this, REWARDED_ID, new AdRequest.Builder().build(),
                new RewardedAdLoadCallback() {
                    @Override public void onAdLoaded(RewardedAd ad) {
                        rewardedAd = ad;
                        // A show was requested while no ad was ready: show it now that one loaded.
                        if (pendingShowRewarded) { pendingShowRewarded = false; showRewardedAd(); }
                    }
                    @Override public void onAdFailedToLoad(LoadAdError e) {
                        rewardedAd = null;
                        // Only a real load failure reports to the game — with the real
                        // AdMob error (code + message) so the reason is visible on the phone.
                        if (pendingShowRewarded) { pendingShowRewarded = false; callJsReward(false, "Ad failed to load (code " + e.getCode() + "): " + e.getMessage()); }
                    }
                });
    }

    private void showRewardedAd() {
        if (rewardedAd == null) {
            // Do NOT report failure here: the ad may load a second later.
            pendingShowRewarded = true;
            loadRewarded();
            return;
        }
        pendingShowRewarded = false;
        rewardEarned = false;
        rewardedAd.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdDismissedFullScreenContent() {
                rewardedAd = null;
                loadRewarded();
                callJsReward(rewardEarned, rewardEarned ? "ok" : "skipped");
            }
            @Override public void onAdFailedToShowFullScreenContent(AdError e) {
                rewardedAd = null;
                loadRewarded();
                callJsReward(false, "Ad failed to show: " + e.getMessage());
            }
        });
        rewardedAd.show(this, item -> rewardEarned = true);
    }

    // ---------- Interstitial (after every 3rd level win) ----------
    private void loadInterstitial() {
        InterstitialAd.load(this, INTERSTITIAL_ID, new AdRequest.Builder().build(),
                new InterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(InterstitialAd ad) { interstitialAd = ad; }
                    @Override public void onAdFailedToLoad(LoadAdError e) { interstitialAd = null; }
                });
    }

    private void showInterstitial() {
        if (interstitialAd == null) {
            // No ad ready: tell the game to carry on — never stall the win screen.
            loadInterstitial();
            callJsInterstitial(false);
            return;
        }
        interstitialAd.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdDismissedFullScreenContent() {
                interstitialAd = null;
                loadInterstitial();
                callJsInterstitial(true);
            }
            @Override public void onAdFailedToShowFullScreenContent(AdError e) {
                interstitialAd = null;
                loadInterstitial();
                callJsInterstitial(false);
            }
        });
        interstitialAd.show(this);
    }

    private void callJsInterstitial(boolean shown) {
        runOnUiThread(() -> webView.evaluateJavascript(
                "window.onInterstitialDone && window.onInterstitialDone(" + shown + ")", null));
    }

    // ---------- Daily reminders ----------
    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "Arrow Puzzle reminders", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Daily reminder to play Arrow Puzzle");
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    private void requestNotificationPermission() {
        // Android 13+ needs a runtime permission to show notifications.
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            scheduleDailyReminder(this);
        }
    }

    private static PendingIntent reminderIntent(Context ctx) {
        Intent i = new Intent(ctx, ReminderReceiver.class);
        return PendingIntent.getBroadcast(ctx, REMINDER_REQ, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void scheduleDailyReminder(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 10);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, c.getTimeInMillis(),
                AlarmManager.INTERVAL_DAY, reminderIntent(ctx));
    }

    public static class ReminderReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context ctx, Intent intent) {
            int day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
            String line = REMINDER_LINES[day % REMINDER_LINES.length];
            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Arrow Puzzle")
                    .setContentText(line)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(line))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, b.build());
        }
    }

    public static class BootReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context ctx, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
                scheduleDailyReminder(ctx);
            }
        }
    }

    // ---------- Lifecycle ----------
    @Override protected void onPause()   { webView.onPause();  super.onPause(); }
    @Override protected void onResume()  { super.onResume(); webView.onResume(); }
    @Override protected void onDestroy() { webView.destroy(); super.onDestroy(); }
}
