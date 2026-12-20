# IzmiliDive build log — 19 Dec 2026 (01:06–01:20 Cairo)

- Relay deployed: Supabase Edge Function `izmilidive-relay` v3 ACTIVE (verify_jwt=false, own x-izmili-token check) on Mashwar project giratslcptyvxcldecfe; table `izmili_commands` created with RLS on and no policies. URL: https://giratslcptyvxcldecfe.supabase.co/functions/v1/izmilidive-relay
- Token generated, stored only in `.relay-secret` (0600, gitignored) + Supabase secret IZMILI_TOKEN + ~/.config/izmilidive.json for the CLI. Not in code/APK.
- Relay verified: unauthorized request = 401; fake-phone round-trip (CLI ping -> poll -> result -> CLI) succeeded in ~8.6s after raising command expiry 60s->180s (VM egress latency). Client uses curl with retries (urllib hit proxy chunking errors).
- APK built locally (no Gradle): downloaded Temurin JDK 17 + Android platform 34 + build-tools 34 zips to ~/workspace/tools (sdkmanager broken through egress proxy, direct zips worked). Manual pipeline in build-apk.sh. IzmiliDive.apk ~25KB, package com.ahmed.izmilidive, minSdk 30, target 34, debug-signed with signing/debug.keystore (gitignored), apksigner verify passed.
- Not tested on a real device: install, accessibility enable, screenshot/gesture on realme 11 5G remain for Ahmed + first live ping.
- GitHub Actions workflow ready in .github/workflows/build.yml but repo not created/pushed (connector cannot create repos or push workflows) — local APK makes this optional for v1.

## v3 (1.2) — speed pass, 19 Dec 2026
Ahmed: «حاسس الموضوع بيكون بطيء جدا». Changes: phone poll 1500ms→250ms,
client result poll 1.5s→0.3s, screenshot 1080px/q60→720px/q55 (multiply image
coords by 1.5 for screen coords), new commands: batch (steps[] executed
phone-side, optional final shot), tap_text, wait_text, wait. Client:
`batch '<json steps>' --shot out.jpg`, `taptext "…"`, `waittext "…"`.
No relay change needed (no type whitelist). APK sent as IzmiliDive-v3.apk.

## 2026-12-19 hub live
- Cloudflare connector connected (usabahrawy@gmail.com); izmilidive-hub deployed, health OK.
- WS handshake hung because DO sent _hello before returning 101; fixed with setTimeout sends. 101 verified, daemon connected, ping ~100ms after persistent connect (handshake ~6.7s via proxy).
- v5 APK (1.4/code5) bakes hub URL default; sent to Ahmed, awaiting install + phone online + latency measure.

## v5–v7 — hub live + Word writing, 19 Dec 2026 (morning Cairo)
- v5: hub handshake fixed (DO sent _hello before 101; deferred sends), persistent WS connected, ping ~100ms; Ahmed installed it and commands reached the phone in <1s (verified live in Word-opening task).
- v6: clipboard-paste typing fallback for Word's custom editor — paste menu/keyboard did not appear from accessibility taps; Ahmed rejected paste route («لا عايزك تكون قادر تكتب»).
- v7 (1.6/code7): own InputMethodService `DiveIME` («IzmiliDive Keyboard») — typeText commits via IME when selected, pendingText held if not yet selected, clipboard fallback kept. APK sent 09:35 Cairo; awaiting Ahmed install + enable keyboard in Settings + select it in Word, then type Lecture 1 (2341) and verify by screenshot. NOT yet verified on device.

## 2026-12-19 v7 IME
- Word custom editor rejects set_text/paste; added DiveIME keyboard, commitText writes anywhere. Verified live: Lecture 1 (2341) written into Word on Ahmed phone via IME.

- v8 select_all via IME performContextMenuAction; formatted Lecture 1 in Word on phone: Times New Roman 14, Justify, line spacing 1.5 (verified screenshot).

## v13 — screen model (20 Dec 2026, Ahmed: «نفّذها»)
Ahmed's point: stop photographing the screen every step; predict the screen's
structure, compare on change, work by reading. Implemented in
DiveAccessibilityService: live snapshot (text/desc/class/bounds/clickable)
maintained from a11y events (window state/content, text, scroll, focus, click)
with 250ms debounce; new commands model / diff / wait_change; screenshot gains
region crop + on-phone 32x32 perceptual hash + if_changed (returns unchanged,
no image); tap/type/swipe/open/back/home/recents replies carry a compact
`change` diff (settle 350ms, opt-out diff:false; type adds
verified_text_visible); batch suppresses per-step diffs and attaches one
overall change. Client: model/diff/waitchange, shot --region/--if-changed.
Hub worker: new read types allowed for ChatGPT bridge, confirm ban unchanged.
versionCode 13, same signing cert as v12 (verified SHA-256 match), apksigner
verify passed. Ping against phone on v12 OK before release. On-device v13
behaviour (model freshness, diff quality, hash stability) awaits Ahmed
installing the update.

## v14 — manual update button (20 Dec 2026, Ahmed)
«ضيف عليه زرار البحث عن اخر تحديث بدل ما اقفل وافتح… وخلي التحميل من جوا البرنامج مش من بره». Added «🔄 البحث عن آخر تحديث» card in MainActivity: immediate manual check of latest GitHub Release, in-app result status (up to date / update available / network failure / no APK asset), in-app DownloadManager download with live progress % then installer via UpdateProvider — no external browser. versionCode 14, same signing cert as v13 (SHA-256 verified identical). Screen model v13 and ChatGPT bridge untouched.
