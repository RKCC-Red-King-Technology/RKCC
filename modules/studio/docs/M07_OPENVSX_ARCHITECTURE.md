# RKCC Studio — Milestone 07: Open VSX Marketplace Architecture

**Date**: `2026-12-17`  
**Branch**: `krishna/editor-marketplace` (branched from verified M06B `7db4ce3` on `krishna/editor-workspace`)  
**Scope**: Production-grade Open VSX Registry marketplace integration extending RKCC Studio's M05/M06 extension pipeline.

---

## 1. Verified Open VSX Registry REST API Contract

Official base URL: `https://open-vsx.org` (Eclipse Foundation; Swagger UI at `/swagger-ui/index.html`, OpenAPI at `/v3/api-docs/registry`). Custom/self-hosted Open VSX instances are supported via configurable `marketplaceRegistryUrl`.

### Endpoints Used
| Operation | Endpoint | Verified Parameters / Behavior |
|---|---|---|
| Search Extensions | `GET /api/-/search` | `query`, `category`, `size` (page size), `offset`, `sortBy` (`relevance`, `downloadCount`, `rating`, `timestamp`), `sortOrder` (`asc`, `desc`), `targetPlatform`, `includeAllVersions` -> returns `offset`, `totalSize`, `extensions[]` |
| Structured Query | `GET /api/-/query` | Supports namespace/extension/version/target lookups across registry records |
| Extension Metadata | `GET /api/{namespace}/{extension}` | Latest version metadata including `files` (`download`, `readme`, `changelog`, `icon`, `license`, `sha256`, `manifest`), `allVersions`, `allTargetPlatformVersions`, `dependencies`, `bundledExtensions`, `preRelease`, `verified`, `deprecated`, `replacement`, `downloadCount`, `averageRating`, `reviewCount` |
| Target Platform Version | `GET /api/{namespace}/{extension}/{targetPlatform}/{version}` | Resolves exact package URLs and checksums for OS/architecture (`win32-x64`, `linux-x64`, `darwin-arm64`, `universal`, etc.) |
| Download Asset / VSIX | `GET {files.download}` / `{files.readme}` / `{files.changelog}` / `{files.icon}` / `{files.sha256}` | Streamed over HTTPS with safe redirect validation and explicit size caps |

### Honest Registry Limitations
1. Search responses omit full `package.json` `contributes`; preliminary marketplace compatibility stays **Provisional / Unknown** until a `.vsix` package manifest is inspected locally.
2. Public endpoints may enforce anonymous rate limits (`429 Too Many Requests` + `Retry-After`).
3. `verified` on Open VSX reflects namespace publishing ownership, **not** RKCC runtime endorsement or code audit.

---

## 2. Layered Integration Architecture

```text
ExtensionsHubView / ExtensionDetailsPane (UI)
  -> MarketplaceService (Async search/debounce/install/update coordinator)
     -> ExtensionRegistryProvider / OpenVsxClient
        -> MarketplaceHttpClient (java.net.http.HttpClient, TLS, redirects, Retry-After)
        -> MarketplaceCacheRepository (disk cache under ExtensionStoragePaths + TTL)
     -> VsixDownloadService (streamed temp .vsix, byte progress, cancel, SHA-256)
     -> Reuse M06 Pipeline:
        VsixInspectionService -> ExtensionCompatibilityAnalyzer -> ExtensionDependencyResolver
        -> ExtensionInstallationPreviewDialog -> ExtensionInstallationService
        -> InstalledExtensionRegistry -> ExtensionLifecycleService / Activation
```

No duplicate extension store or parallel installer is created; locally imported and marketplace-installed extensions share `InstalledExtensionRegistry` and `registry/installed-extensions.json`.

---

## 3. Security & Trust Boundaries

1. **TLS & URL Hygiene**: Strict certificate verification; HTTPS enforced for remote assets (`http://` allowed only for explicit local test loopback or localhost development URLs). Cross-origin redirects validated before download/asset fetch.
2. **Streamed Download Limits**: `VsixDownloadService` enforces `ExtensionSecurityPolicy` byte bounds (`100 MB` max `.vsix`) while streaming even when `Content-Length` is missing/inaccurate; incomplete temp files are deleted on error/cancellation.
3. **Integrity Tracking**: Published `files.sha256` is verified when available, and local SHA-256 hashes are always recorded as integrity metadata (never represented as publisher signature proof).
4. **Untrusted Content**: README/Changelog Markdown renders via a native script-free JavaFX renderer (`MarketplaceMarkdownRenderer`) blocking HTML/JS injection, local file URLs, and unconfirmed link navigation. Icon downloads reject oversized payloads and block active/SVG script content.
