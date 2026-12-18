package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * User-specific extension storage directory layout separated cleanly from VS Code's own
 * installation directories and the RKCC source repository.
 */
public final class ExtensionStoragePaths {

    private final Path rootDirectory;
    private final Path inventoriesDirectory;
    private final Path packagesDirectory;
    private final Path resourcesDirectory;
    private final Path themeResourcesDirectory;
    private final Path snippetResourcesDirectory;
    private final Path languageResourcesDirectory;
    private final Path grammarResourcesDirectory;
    private final Path configDirectory;
    private final Path tempDirectory;
    private final Path installedDirectory;
    private final Path registryDirectory;
    private final Path marketplaceCacheDirectory;

    public ExtensionStoragePaths(Path rootDirectory) {
        this.rootDirectory = Objects.requireNonNull(rootDirectory, "rootDirectory must not be null")
            .toAbsolutePath().normalize();
        this.inventoriesDirectory = this.rootDirectory.resolve("inventories");
        this.packagesDirectory = this.rootDirectory.resolve("packages");
        this.resourcesDirectory = this.rootDirectory.resolve("resources");
        this.themeResourcesDirectory = this.resourcesDirectory.resolve("themes");
        this.snippetResourcesDirectory = this.resourcesDirectory.resolve("snippets");
        this.languageResourcesDirectory = this.resourcesDirectory.resolve("languages");
        this.grammarResourcesDirectory = this.resourcesDirectory.resolve("grammars");
        this.configDirectory = this.rootDirectory.resolve("config");
        this.tempDirectory = this.rootDirectory.resolve("temp");
        this.installedDirectory = this.rootDirectory.resolve("installed");
        this.registryDirectory = this.rootDirectory.resolve("registry");
        this.marketplaceCacheDirectory = this.rootDirectory.resolve("cache").resolve("marketplace");
    }

    public static ExtensionStoragePaths defaultPaths() {
        return new ExtensionStoragePaths(resolveDefaultRootDirectory());
    }

    public static Path resolveDefaultRootDirectory() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            Path base = (localAppData != null && !localAppData.isBlank())
                ? Path.of(localAppData)
                : Path.of(System.getProperty("user.home"), "AppData", "Local");
            return base.resolve("RKCCStudio").resolve("extensions");
        }
        if (os.contains("mac")) {
            return Path.of(
                System.getProperty("user.home"),
                "Library",
                "Application Support",
                "RKCCStudio",
                "extensions"
            );
        }
        String xdg = System.getenv("XDG_DATA_HOME");
        Path base = (xdg != null && !xdg.isBlank())
            ? Path.of(xdg)
            : Path.of(System.getProperty("user.home"), ".local", "share");
        return base.resolve("rkcc-studio").resolve("extensions");
    }

    public void ensureDirectoriesExist() throws IOException {
        Files.createDirectories(rootDirectory);
        Files.createDirectories(inventoriesDirectory);
        Files.createDirectories(packagesDirectory);
        Files.createDirectories(resourcesDirectory);
        Files.createDirectories(themeResourcesDirectory);
        Files.createDirectories(snippetResourcesDirectory);
        Files.createDirectories(languageResourcesDirectory);
        Files.createDirectories(grammarResourcesDirectory);
        Files.createDirectories(configDirectory);
        Files.createDirectories(tempDirectory);
        Files.createDirectories(installedDirectory);
        Files.createDirectories(registryDirectory);
        Files.createDirectories(marketplaceCacheDirectory);
    }

    public Path installedExtensionRoot(String safeExtensionId) {
        Path resolved = installedDirectory.resolve(safeExtensionId).normalize();
        if (!resolved.startsWith(installedDirectory) || resolved.equals(installedDirectory)) {
            throw new IllegalArgumentException("Extension root escapes installed storage: " + safeExtensionId);
        }
        return resolved;
    }

    public Path installedExtensionVersionDir(String safeExtensionId, String safeVersion) {
        Path extRoot = installedExtensionRoot(safeExtensionId);
        Path versionDir = extRoot.resolve(safeVersion).normalize();
        if (!versionDir.startsWith(extRoot) || versionDir.equals(extRoot)) {
            throw new IllegalArgumentException("Extension version escapes installed storage: " + safeVersion);
        }
        return versionDir;
    }

    public Path rootDirectory() {
        return rootDirectory;
    }

    public Path inventoriesDirectory() {
        return inventoriesDirectory;
    }

    public Path defaultInventoryFile() {
        return inventoriesDirectory.resolve("extensions-inventory.json");
    }

    public Path packagesDirectory() {
        return packagesDirectory;
    }

    public Path resourcesDirectory() {
        return resourcesDirectory;
    }

    public Path themeResourcesDirectory() {
        return themeResourcesDirectory;
    }

    public Path snippetResourcesDirectory() {
        return snippetResourcesDirectory;
    }

    public Path languageResourcesDirectory() {
        return languageResourcesDirectory;
    }

    public Path grammarResourcesDirectory() {
        return grammarResourcesDirectory;
    }

    public Path configDirectory() {
        return configDirectory;
    }

    public Path tempDirectory() {
        return tempDirectory;
    }

    public Path installedDirectory() {
        return installedDirectory;
    }

    public Path registryDirectory() {
        return registryDirectory;
    }

    public Path installedRegistryFile() {
        return registryDirectory.resolve("installed-extensions.json");
    }

    public Path marketplaceCacheDirectory() {
        return marketplaceCacheDirectory;
    }

    public Path marketplaceCacheFile(String safeKey) {
        if (safeKey == null || safeKey.isBlank()
            || safeKey.contains("..") || safeKey.contains("/") || safeKey.contains("\\") || safeKey.contains("\0")) {
            throw new IllegalArgumentException("Unsafe marketplace cache filename: " + safeKey);
        }
        Path resolved = marketplaceCacheDirectory.resolve(safeKey).normalize();
        if (!resolved.startsWith(marketplaceCacheDirectory) || resolved.equals(marketplaceCacheDirectory)) {
            throw new IllegalArgumentException("Cache path escapes marketplace cache directory: " + safeKey);
        }
        return resolved;
    }
}
