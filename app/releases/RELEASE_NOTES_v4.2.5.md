# 🚀✨ RNA. TV — v4.2.5 "Verified SHA-256 Flow, Ultra-Lite Browser Fix, Plugin Focus & Global Remote" Release

<!-- SUMMARY_START -->
> **RNA. TV v4.2.5 hardens update security and fixes TV/Mobile SHA-256 verification with live "Downloading SHA-256 checksum..." and "Verifying SHA-256 checksum..." status steps (fetching fresh `SHA256SUMS.txt` with BOM handling and retries), keeps the TV Updates and More Apps progress card smoothly animated above the description, fixes the Ultra-Lite Mode Browser crash, adds clear D-pad focus across RNA Plugin v0.05 dock tiles and the Apps grid, routes phone remote presses globally across all apps via Accessibility Service when ADB-as-remote is off, and locks Mobile and TV update toggle switches to the app palette.**
<!-- SUMMARY_END -->

---

## 📦 Downloads

| Asset | File | Notes |
| :--- | :--- | :--- |
| 📱 **GitHub Release APK** | [`RNA-v4.2.5-github.apk`](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/RNA-v4.2.5-github.apk) | Main launcher with verified in-app auto updates |
| 🛡️ **RNA Plugin APK** | [`RNA-Plugin-v0.05-github.apk`](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/RNA-Plugin-v0.05-github.apk) | Optional pure-Java failsafe HOME launcher (v0.05) |
| 📂 **Source Code Archive** | [`RNA-v4.2.5.source-code.zip`](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/RNA-v4.2.5.source-code.zip) | Full repository snapshot |
| 🔐 **SHA-256 Checksums** | [`SHA256SUMS.txt`](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/SHA256SUMS.txt) | Verify APK & archive integrity |

**[⬇️ Download RNA. TV APK](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/RNA-v4.2.5-github.apk)** · **[🛡️ Download RNA Plugin APK](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/RNA-Plugin-v0.05-github.apk)** · **[📂 Source Code](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/RNA-v4.2.5.source-code.zip)** · **[🔐 Checksums](https://github.com/frosty-sys/rnatv/releases/download/v4.2.5/SHA256SUMS.txt)**

Verify downloads locally:
```bash
sha256sum -c SHA256SUMS.txt
```

---

## 🌟 At a Glance

| Area | Headline Feature | Modes |
| :--- | :--- | :--- |
| 🔐 **SHA-256 Verification** | Fresh `SHA256SUMS.txt` fetch with BOM stripping & retry, live checksum status steps, and strict cert/hash rejection | TV, Mobile & Plugin |
| 📲 **Updates & More Apps UI** | Animated download card sits above the description, Activity context unwrapping keeps installs in-task, and explicit switch colors prevent dynamic M3 overrides | TV & Mobile |
| 🌐 **Ultra-Lite Browser** | Fixed background-thread `WebView.getUrl()` crash, added safe fallback view if WebView is missing, and wired D-pad Down into the URL bar | Ultra Lite Mode |
| 🎯 **RNA Plugin v0.05** | New RNA logo + plug badge icon & TV banner plus unmistakable D-pad focus rings across dock tiles, nav tabs, and the Apps grid | RNA Plugin |
| 📱 **Global Phone Remote** | With ADB-as-remote off (default), Accessibility Service handles remote presses globally across all apps before IME or InputManager | TV & Mobile Remote |
| 🎮 **Passthrough & Obsidian** | Hold OK (600 ms) exits passthrough mode, bottom update banner hides on Back, and unified obsidian palette across dialogs | Standard & Ultra Lite |

---

## 🎉 What's New in v4.2.5

### 🔐 Reliable SHA-256 Checksum Verification & Update Flow
- **Authoritative Fresh `SHA256SUMS.txt` Lookup**: `RnaApkVerifier` now strips UTF-8 BOM bytes (`\uFEFF`) so line 1 (`RNA-v4.2.5-github.apk`) always parses cleanly, retries transient fetches on slow TV Wi-Fi (10 s timeout), and checks fresh `SHA256SUMS.txt` from the trusted release URL/mirror before falling back to a cached JSON hint.
- **Explicit Checksum Status Steps**: After downloading RNA. TV or RNA Plugin APKs, both TV and Mobile updaters now display **Downloading SHA-256 checksum...** followed by **Verifying SHA-256 checksum...** without exposing `SHA256SUMS.txt` as a separate download item in the app.
- **Strict Certificate & Hash Enforcement**: Missing or mismatched signing certificates, mismatched plugin host certificates, and mismatched SHA-256 hashes immediately delete the downloaded APK with no override. When `SHA256SUMS.txt` is unreachable (after package name, version code, and signing certificate pass), **Cancel** is focused by default and **Install Anyway** stays tucked behind **Advanced**.
- **In-App Ultra-Lite Updates**: Ultra-Lite Mode's Updates drawer now launches verified in-app background downloads instead of opening an external browser URL, and the stale `RNA-Plugin-v0.04-github.apk` fallback string is updated to `v0.05`.
- **Wireless ADB Pairing Hardening**: `RnaAdbSpake2` validates the peer RSA key header byte and zeros out sensitive key and pairing code buffers in a `finally` block.

### 📲 TV Updates & More Apps Layout, Install Flow & Switch Colors
- **Download Card Above Description**: On both the **Updates** and **More Apps** detail screens, the download progress card now smoothly expands **above** the description (`AnimatedVisibility`), pushing the description down and scrolling back to the top instead of jumping off-screen.
- **Stable In-Task Package Installer**: `promptInstallApkFile` unwraps `ContextWrapper` around the host `Activity` so launching the installer from inside a Compose dialog stays cleanly in-task instead of bouncing back to Home.
- **Guarded Plugin Metadata Refresh**: Late `fetchPluginStoreStatus()` responses no longer overwrite another selected app in More Apps.
- **Consistent Switch Colors**: All Mobile Updates switches (`Disable SHA-256 check`, `Update notifications`, `Companion app notifications`) and TV notification switches now use explicit `SwitchDefaults.colors(...)` matching the app palette instead of dynamic M3 Expressive colors.

### 🌐 Ultra-Lite Browser & Global Phone Remote Fixes
- **Ultra-Lite Browser Crash Fixed**: Replaced background-thread `view?.url` reads inside `shouldInterceptRequest` with a thread-safe `@Volatile currentPageUrl`, wrapped `WebView` initialization with a clean unavailable fallback, and wired D-pad **Down** from the top bar into the browser URL input.
- **Phone Remote Works Across All Apps**: When **Use ADB as remote** is **OFF** (default), `RnaControllerNetworkBridge` now dispatches external-app remote presses through `RnaHomeInterceptorService` (Accessibility Service) first so an unbound IME or silent `InputManager` cannot swallow D-pad, Back, Home, Select, or Media buttons.

### 🎯 RNA Plugin v0.05 Focus & Branding + Passthrough & Obsidian UI
- **Crisp D-Pad Focus in RNA Plugin**: Enabled `duplicateParentState="true"` on favorite dock frames so white focus rings render around **Restore RNA**, pinned favorites, **+ Add Apps**, and **Recovery** tiles; added `state_selected` / `state_activated` rings to `tile_legacy_app.xml` for the Apps `GridView`; added subtle `1.07f` scale feedback on dock tiles; and fixed dark-on-light text contrast for focused/selected **Home** and **Apps** tabs.
- **New RNA Plugin v0.05 Icon & Banner**: Replaced the old green-shield icon with the RNA helix logo and bottom-right plug badge, complete with API 26+ adaptive icon safe-zone padding and matching TV banner.
- **Passthrough Input & Obsidian Theme**: Hold **OK / Enter / A** for 600 ms in `MODE_PASSTHROUGH` to return to `MODE_DPAD`; Ultra-Lite **Back** closes active overlays cleanly; the pending update banner sits at the bottom and hides for the session on **Back**; and obsidian surfaces/focus highlights are unified across Control Panel, AI dialogs, and pairing UI.

---

## 💡 Quick Start Tips

1. **Global Phone Remote Without ADB**: Keep **Use ADB as remote** toggled **OFF** and make sure RNA's Accessibility Service is enabled on your TV—your phone remote then controls external apps like YouTube, Netflix, and Settings directly.
2. **Escape Passthrough Mode in Web Apps**: Whenever a web app is in `Passthrough` mode, **hold OK for ~0.6 s** to switch back to D-Pad navigation, or **hold Back** to open the quick menu.
3. **Unavailable Checksum Recovery**: If an update mirror cannot reach `SHA256SUMS.txt` (after signing certificate verification passes), select **Cancel** to stay safe, or expand **Advanced → Install Anyway** only when you trust the release.

---

## 📋 Upgrade & Compatibility Notes

- **✅ Safe Direct Update**: Install directly over your existing RNA. TV installation or update via the in-app **Updates** drawer. All saved chats, paired remotes, network shares, profiles, parental limits, triggers, bookmarks, fonts, and launcher layouts are preserved.
- **📱 Version Info**: `RNA. TV v4.2.5` (`versionCode 425`) • `RNA Plugin v0.05` (`versionCode 5`) • Android 6.0+ (API 23+) • Standard & Ultra Performance Modes.
- **💬 Feedback & Security**: Report bugs on GitHub or report security issues privately via [GitHub Security Advisories](https://github.com/frosty-sys/rnatv/security/advisories).
