# Arrow Puzzle

Canvas arrow puzzle game (tap the arrow whose forward path is clear so it
slides out; a blocked tap costs 1 of 3 hearts). Endless procedurally
generated levels, Daily puzzle, hints, eraser, coins, score + combo — all in
`app/src/main/assets/index.html`.

Android wrapper: Java WebView (same structure as Puzzle Meadow), Gradle 8.7 /
AGP 8.5.2. Hearts-out and hints-out both offer a **Rewarded Ad** via the
`Android.showRewardedAd()` JS bridge; the game grants the reward through
`window.onRewardResult(ok, reason)`.

AdMob TEST IDs only for now — replace with the real Arrow Puzzle App ID
(manifest) and Rewarded unit ID (MainActivity) before any release.
