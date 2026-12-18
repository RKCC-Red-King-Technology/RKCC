# RKCC Studio — Milestone 07 Testing & Live Verification Report

**Date:** 2026-12-18 (Asia/Kolkata, +0530)  
**Branch:** `krishna/editor-marketplace`  
**Base Commit (Verified M06B):** `7db4ce3`

## 1. Automated Regression & Unit Suite Summary

| Suite | Command | Result | Duration |
|---|---|---|---|
| Full Java Suite (`207` main sources, `33` test classes) | `mvn -o -f modules/studio/pom.xml clean verify` | **86 tests run, 0 failures, 0 errors, 0 skipped** | 38.4s |
| Python Extension Capture Suite | `python -m unittest discover -s modules/studio/scripts -v` | **6 tests run, 0 failures, 0 errors** | 0.48s |

### Milestone 07 Test Suites Added

1. `OpenVsxClientAndCacheTest` (**3 tests passed**)
   - Embedded Open VSX `/api/-/search` query construction, pagination metadata, target platform matching, and TTL cache hit verification.
   - HTTP `429` `Retry-After` recovery, non-retry on permanent `404` client errors, malformed JSON handling (`INVALID_RESPONSE`), remote plain-HTTP rejection (`SECURITY_BLOCKED`), and offline `503` stale-cache fallback.
   - Disk cache TTL expiry, corrupted JSON cache auto-purge recovery, and `MarketplaceService` monotonic search sequence guard discarding slow stale search responses.
2. `VsixDownloadAndMarketplaceInstallTest` (**2 tests passed**)
   - Streamed `.vsix` download with SHA-256 verification against published digest, archive inspection, transactional installation into `InstalledExtensionRegistry`, temp file cleanup, pre-release filtering, and `1.0.0 -> 2.0.0` upgrade detection/commit.
   - Rejection of corrupted SHA-256 digests with temp cleanup, ZIP signature validation rejecting non-ZIP payloads, and ZIP Slip (`../../escaped-payload.txt`) package blocking.
3. `MarketplaceUiAndSecurityTest` (**3 tests passed**)
   - Script-free `MarketplaceMarkdownRenderer` stripping `<script>` / raw HTML tags and blocking `javascript:`, `file:`, `data:` links while keeping clickable `https:` links.
   - `MarketplaceIconLoader` blocking `.svg`, `<svg>`, `<!doctype html>`, and plain remote `http://` icons while decoding valid PNG payloads.
   - `ExtensionsHubView` live `Marketplace` search population inside JavaFX `ListView` plus `SettingsView` Clear Marketplace Cache button callback.

## 2. Live Open VSX Registry (`https://open-vsx.org`) Verification

Executed against live `https://open-vsx.org` inside the full `MainShell` desktop application with isolated temporary storage:

- Default Marketplace Browse: **20 of 25,380** live Open VSX extensions retrieved, extension PNG/JPEG icons fetched over Open VSX CDN redirects cleanly, and incompatible target platforms (e.g., `Alpine Linux ARM64`) safely disabled from install.
- Live Query `"prettier"`: Returned **20 of 72** matching extensions; `esbenp.prettier-vscode` (`v12.4.0`) rendered native script-free Markdown README, versions list, and compatibility breakdown.
- Live Download + SHA-256 Verification + Transactional Install (`dracula-theme.theme-dracula@2.25.1`):
  - Downloaded **483,084 bytes** in **1,116 ms** (download + inspection + compatibility prep).
  - Verified SHA-256 digest `f4d8c28fc64874b1b959cc90dbd39c84d5d35c9cf203e32b7a758dc9abf5b1cb` against Open VSX `.sha256` asset (`verified=true`).
  - Classified `SUPPORTED_DECLARATIVE`; installed cleanly into `InstalledExtensionRegistry`; registered `3` active color themes (`Midnight Violet`, `Dracula`, `Dracula Soft`); appeared synchronized in `Installed` tab and status summary.
- Live Update Check (`checkForUpdatesAsync`): Queried Open VSX and reported `0` pending updates after installing latest `v2.25.1`.

## 3. Verified Application Screenshots

- [01-marketplace-search-openvsx.png](screenshots/milestone-07/01-marketplace-search-openvsx.png)
- [02-marketplace-details-readme.png](screenshots/milestone-07/02-marketplace-details-readme.png)
- [03-marketplace-installed-sync.png](screenshots/milestone-07/03-marketplace-installed-sync.png)
- [04-marketplace-updates-settings.png](screenshots/milestone-07/04-marketplace-updates-settings.png)
