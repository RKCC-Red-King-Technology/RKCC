package rkcc.studio.marketplace;

import rkcc.studio.extensions.ExtensionSecurityPolicy;
import rkcc.studio.extensions.ExtensionStoragePaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Streams remote .vsix extension packages into isolated temporary storage under
 * ExtensionSecurityPolicy byte caps, enforces cancellation cleanup, and verifies published
 * SHA-256 digests when provided by the registry.
 */
public final class VsixDownloadService {

    private static final String TEMP_PREFIX = "mkt-download-";

    private final ExtensionStoragePaths storagePaths;
    private final MarketplaceHttpClient httpClient;

    public VsixDownloadService(
        ExtensionStoragePaths storagePaths,
        MarketplaceHttpClient httpClient
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    }

    public MarketplaceModels.DownloadResult downloadVsix(
        MarketplaceModels.ExtensionId extensionId,
        MarketplaceModels.ExtensionVersion versionMeta,
        MarketplaceHttpClient.ByteProgressConsumer progressConsumer,
        BooleanSupplier cancelRequested
    ) throws IOException {
        Objects.requireNonNull(extensionId, "extensionId must not be null");
        Objects.requireNonNull(versionMeta, "versionMeta must not be null");

        String safeId;
        try {
            safeId = ExtensionSecurityPolicy.validateExtensionId(extensionId.canonicalId());
        } catch (rkcc.studio.extensions.ExtensionOperationException ex) {
            throw new IOException(ex.getMessage(), ex);
        }
        String downloadUrl = versionMeta.assets() != null ? versionMeta.assets().downloadUrl() : "";
        if (downloadUrl == null || downloadUrl.isBlank()) {
            throw new IOException("Registry metadata does not provide a VSIX download URL for "
                + safeId + "@" + versionMeta.version());
        }

        storagePaths.ensureDirectoriesExist();
        String token = UUID.randomUUID().toString();
        Path partFile = storagePaths.tempDirectory().resolve(TEMP_PREFIX + token + ".vsix.part").normalize();
        Path finalVsixFile = storagePaths.tempDirectory().resolve(TEMP_PREFIX + token + ".vsix").normalize();
        if (!partFile.startsWith(storagePaths.tempDirectory())
            || !finalVsixFile.startsWith(storagePaths.tempDirectory())) {
            throw new IOException("Download path escapes temporary extension directory.");
        }

        try {
            MarketplaceHttpClient.StreamDownloadOutcome outcome = httpClient.streamToFile(
                downloadUrl,
                partFile,
                ExtensionSecurityPolicy.MAX_ARCHIVE_BYTES,
                progressConsumer,
                cancelRequested
            );

            if (!outcome.success()) {
                deleteQuietly(partFile);
                String msg = outcome.error() != null ? outcome.error().message() : "Download failed.";
                throw new IOException(msg);
            }
            if (outcome.bytesWritten() <= 4 || !hasZipSignature(partFile)) {
                deleteQuietly(partFile);
                throw new IOException("Downloaded file is not a valid VSIX/ZIP package.");
            }

            String expectedSha = normalizeSha256(versionMeta.downloadSha256Hex());
            String actualSha = normalizeSha256(outcome.sha256Hex());
            boolean checksumVerified = false;
            if (!expectedSha.isEmpty()) {
                if (!expectedSha.equals(actualSha)) {
                    deleteQuietly(partFile);
                    throw new IOException(
                        "SHA-256 verification failed for " + safeId + "@" + versionMeta.version()
                            + " (expected " + expectedSha + ", computed " + actualSha + ")."
                    );
                }
                checksumVerified = true;
            }

            Files.move(partFile, finalVsixFile, StandardCopyOption.REPLACE_EXISTING);
            return new MarketplaceModels.DownloadResult(
                finalVsixFile,
                outcome.bytesWritten(),
                actualSha,
                expectedSha,
                checksumVerified,
                outcome.finalUri()
            );
        } catch (IOException ex) {
            deleteQuietly(partFile);
            deleteQuietly(finalVsixFile);
            throw ex;
        }
    }

    public void cleanupTempDownload(Path downloadedFile) {
        if (downloadedFile == null) {
            return;
        }
        Path normalized = downloadedFile.toAbsolutePath().normalize();
        if (normalized.startsWith(storagePaths.tempDirectory())) {
            deleteQuietly(normalized);
        }
    }

    public int sweepAbandonedDownloads() {
        Path tempDir = storagePaths.tempDirectory();
        if (!Files.isDirectory(tempDir)) {
            return 0;
        }
        int deleted = 0;
        try (var stream = Files.list(tempDir)) {
            for (Path p : stream.toList()) {
                String name = p.getFileName() != null ? p.getFileName().toString() : "";
                if (name.startsWith(TEMP_PREFIX) && Files.isRegularFile(p)) {
                    deleteQuietly(p);
                    deleted++;
                }
            }
        } catch (IOException ignored) {
        }
        return deleted;
    }

    private static boolean hasZipSignature(Path file) {
        byte[] header = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(header);
            return read >= 4
                && header[0] == 0x50
                && header[1] == 0x4B
                && (header[2] == 0x03 || header[2] == 0x05 || header[2] == 0x07)
                && (header[3] == 0x04 || header[3] == 0x06 || header[3] == 0x08);
        } catch (IOException ignored) {
            return false;
        }
    }

    private static String normalizeSha256(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }
}
