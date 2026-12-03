package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * User-specific extension storage directory layout separated cleanly from VS Code's own
 * installation directories.
 */
public final class ExtensionStoragePaths {

    private final Path rootDirectory;
    private final Path inventoriesDirectory;
    private final Path packagesDirectory;
    private final Path resourcesDirectory;
    private final Path configDirectory;
    private final Path tempDirectory;
    private final Path installedDirectory;

    public ExtensionStoragePaths(Path rootDirectory) {
        this.rootDirectory = Objects.requireNonNull(rootDirectory, "rootDirectory must not be null")
            .toAbsolutePath().normalize();
        this.inventoriesDirectory = this.rootDirectory.resolve("inventories");
        this.packagesDirectory = this.rootDirectory.resolve("packages");
        this.resourcesDirectory = this.rootDirectory.resolve("resources");
        this.configDirectory = this.rootDirectory.resolve("config");
        this.tempDirectory = this.rootDirectory.resolve("temp");
        this.installedDirectory = this.rootDirectory.resolve("installed");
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
        Files.createDirectories(configDirectory);
        Files.createDirectories(tempDirectory);
        Files.createDirectories(installedDirectory);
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

    public Path configDirectory() {
        return configDirectory;
    }

    public Path tempDirectory() {
        return tempDirectory;
    }

    public Path installedDirectory() {
        return installedDirectory;
    }
}
