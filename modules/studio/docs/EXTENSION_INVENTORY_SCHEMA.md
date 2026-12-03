# RKCC Studio — Extension Inventory Schema (`v1.0.0`)

## 1. Purpose

The versioned JSON inventory (`schemaVersion: "1.0.0"`) serves as the explicit interchange contract between the Python capture script (`modules/studio/scripts/capture-vscode-extensions.py`) and RKCC Studio's Java parser (`ExtensionInventoryRepository`).

Inventory files are written via sibling temporary files + atomic rename (`os.replace` / `ATOMIC_MOVE`) so failed runs never leave truncated or corrupt JSON.

---

## 2. Top-Level Fields

```json
{
  "schemaVersion": "1.0.0",
  "captureTimestamp": "2026-12-01T02:58:20+05:30",
  "platform": "windows",
  "discoverySources": [
    {
      "sourceId": "vscode-default-dir",
      "sourceType": "VSCODE_DEFAULT_DIR",
      "location": "...",
      "available": true,
      "discoveredCount": 47,
      "notes": "..."
    }
  ],
  "summary": {
    "totalDiscovered": 47,
    "uniqueExtensionIds": 46,
    "validManifests": 47,
    "invalidManifests": 0,
    "duplicateRecords": 1,
    "importCandidates": 3,
    "requiresHostCount": 43,
    "unsupportedCount": 0,
    "unknownCount": 1
  },
  "warnings": [],
  "errors": [],
  "extensions": []
}
```

---

## 3. Extension Record Structure (`extensions[]`)

- **Identity & Metadata**: `extensionId` (`publisher.name` lowercase), `name`, `displayName` (`package.nls.json` resolved when present), `publisher`, `version`, `description`, `license`, `categories`, `keywords`, `repositoryUrl`, `homepageUrl`, `iconRelativePath`.
- **Runtime & Dependency Graph**: `engines` (e.g. `vscode`), `activationEvents`, `mainEntryPoint`, `browserEntryPoint`, `extensionDependencies`, `extensionPack`.
- **Contribution Payload**: `contributes` (sanitized snapshot), `detectedContributionPoints` (sorted key names), `unknownFields` (bounded non-standard manifest fields).
- **Provenance & Validation**: `installationSource`, `localPath`, `cliListedVersions`, `duplicateVersions`, `isDuplicateVersion`, `manifestValid`, `validationErrors`, `validationWarnings`, `installedInRkcc`.
- **Compatibility Block**:
  - `state`: `DISCOVERED | MANIFEST_VALID | IMPORT_CANDIDATE | REQUIRES_HOST | UNSUPPORTED | UNKNOWN | INVALID`
  - `primaryCategory`: Specific `CompatibilityCategory` value
  - `categories`: Full list of matched categories
  - `detectedRequirements`: Facts directly observed in the manifest/files
  - `inferredRequirements`: Runtime/importer requirements inferred from detected fields
  - `explanation`: Human-readable rationale

---

## 4. Duplicate & Multi-Version Preservation

When multiple installations share the same `publisher.name` identifier (for example `openai.chatgpt@26.1106.51428` and `openai.chatgpt@26.1120.50957`, or copies across standard VS Code and Insiders), every distinct installation is preserved cleanly in `extensions[]` with `isDuplicateVersion: true`, a complete `duplicateVersions` list, and an explicit capture warning. Conflicting versions are never silently overwritten.

Synthetic fixtures for automated testing live at `src/test/resources/extensions/synthetic-inventory-v1.json`. Real user inventories stay outside Git under `%LOCALAPPDATA%\RKCCStudio\extensions\inventories\`.
