package rkcc.studio.marketplace;

import java.util.Collection;
import java.util.Locale;

/**
 * Open VSX target platform identifiers with host OS/architecture matching and safe package selection
 * so platform-specific native binaries are never silently installed on an incompatible host.
 */
public enum MarketplaceTargetPlatform {
    UNIVERSAL("universal", "Universal"),
    WIN32_X64("win32-x64", "Windows x64"),
    WIN32_ARM64("win32-arm64", "Windows ARM64"),
    LINUX_X64("linux-x64", "Linux x64"),
    LINUX_ARM64("linux-arm64", "Linux ARM64"),
    LINUX_ARMHF("linux-armhf", "Linux ARMhf"),
    ALPINE_X64("alpine-x64", "Alpine Linux x64"),
    ALPINE_ARM64("alpine-arm64", "Alpine Linux ARM64"),
    DARWIN_X64("darwin-x64", "macOS Intel (x64)"),
    DARWIN_ARM64("darwin-arm64", "macOS Apple Silicon (ARM64)"),
    UNKNOWN("unknown", "Unknown Platform");

    private final String id;
    private final String displayName;

    MarketplaceTargetPlatform(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static MarketplaceTargetPlatform parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNIVERSAL;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if ("default".equals(norm) || "any".equals(norm)) {
            return UNIVERSAL;
        }
        for (MarketplaceTargetPlatform value : values()) {
            if (value.id.equals(norm)) {
                return value;
            }
        }
        return UNKNOWN;
    }

    public static MarketplaceTargetPlatform detectHostPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean isArm64 = arch.contains("aarch64") || arch.contains("arm64");
        boolean isArm32 = arch.startsWith("arm") && !isArm64;
        boolean isX64 = arch.contains("64") && !isArm64;

        if (os.contains("win")) {
            return isArm64 ? WIN32_ARM64 : (isX64 ? WIN32_X64 : UNKNOWN);
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return isArm64 ? DARWIN_ARM64 : (isX64 ? DARWIN_X64 : UNKNOWN);
        }
        if (os.contains("linux")) {
            if (isArm64) {
                return LINUX_ARM64;
            }
            if (isArm32) {
                return LINUX_ARMHF;
            }
            return isX64 ? LINUX_X64 : UNKNOWN;
        }
        return UNKNOWN;
    }

    public boolean isUniversal() {
        return this == UNIVERSAL;
    }

    public boolean isCompatibleWithHost(MarketplaceTargetPlatform host) {
        if (this == UNIVERSAL) {
            return true;
        }
        if (this == UNKNOWN || host == null || host == UNKNOWN) {
            return false;
        }
        return this == host;
    }

    /**
     * Selects exact host platform build if published, else universal package, else null if only
     * incompatible platform-specific builds exist.
     */
    public static MarketplaceTargetPlatform selectBestForHost(
        Collection<MarketplaceTargetPlatform> available,
        MarketplaceTargetPlatform host
    ) {
        if (available == null || available.isEmpty()) {
            return UNIVERSAL;
        }
        if (host != null && host != UNKNOWN && available.contains(host)) {
            return host;
        }
        if (available.contains(UNIVERSAL)) {
            return UNIVERSAL;
        }
        return null;
    }

    @Override
    public String toString() {
        return displayName + " (" + id + ")";
    }
}
