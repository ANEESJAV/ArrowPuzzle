package com.anees.arrowpuzzle;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

public class MainActivity extends Activity {

    // AdMob Rewarded unit. TEST ID for now — replace with the real Arrow Puzzle
    // rewarded unit ID (ca-app-pub-4167860509730809/...) when the user sends it.
    private static final String REWARDED_ID = "ca-app-pub-3940256099942544/5224354917";

    private WebView webView;
    private RewardedAd rewardedAd;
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
    }

    // ---------- JS bridge ----------
    private class Bridge {
        @JavascriptInterface
        public void showRewardedAd() { runOnUiThread(MainActivity.this::showRewardedAd); }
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

    // ---------- Lifecycle ----------
    @Override protected void onPause()   { webView.onPause();  super.onPause(); }
    @Override protected void onResume()  { super.onResume(); webView.onResume(); }
    @Override protected void onDestroy() { webView.destroy(); super.onDestroy(); }
}
