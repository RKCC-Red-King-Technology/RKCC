package rkcc.studio.ui.extensions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.extensions.ExtensionCompatibilityAnalyzer;
import rkcc.studio.extensions.ExtensionContribution;
import rkcc.studio.extensions.ExtensionDescriptor;
import rkcc.studio.extensions.ExtensionManifest;
import rkcc.studio.extensions.VsixInspectionService;
import rkcc.studio.services.NotificationService;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Scrollable details panel displaying full manifest metadata, detected contributions, compatibility
 * classification rationale, validated external actions, and transparent VSIX inspection reports.
 */
public final class ExtensionDetailsPane extends VBox {

    private static final ObjectMapper PRETTY_JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final NotificationService notificationService;
    private final Runnable onRefreshRequested;

    private ExtensionDescriptor activeDescriptor;
    private VsixInspectionService.VsixInspectionReport latestVsixReport;
    private boolean showManifestRaw = false;
    private boolean showContributionDetails = true;

    public ExtensionDetailsPane(
        NotificationService notificationService,
        Runnable onRefreshRequested
    ) {
        super(12);
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.onRefreshRequested = Objects.requireNonNull(
            onRefreshRequested, "onRefreshRequested must not be null");
    }

    public void showDescriptor(ExtensionDescriptor descriptor, VsixInspectionService.VsixInspectionReport vsixReport) {
        this.activeDescriptor = descriptor;
        this.latestVsixReport = vsixReport;
        render();
    }

    public void render() {
        getChildren().clear();

        if (latestVsixReport != null && (activeDescriptor == null
            || Objects.equals(activeDescriptor.localPath(), latestVsixReport.vsixPath()))) {
            getChildren().add(buildVsixSummaryPanel(latestVsixReport));
        }

        if (activeDescriptor == null) {
            VBox empty = new VBox(8);
            empty.getStyleClass().add("surface-panel");
            Label title = new Label("Extension Details & Compatibility Inspector");
            title.getStyleClass().add("welcome-heading");
            Label body = new Label(
                "Select a discovered extension from the list to inspect its manifest, detected "
                    + "contribution points, entry points, and compatibility classification.\n\n"
                    + "RKCC Studio keeps discovery strictly read-only: no third-party JavaScript, "
                    + "hooks, or extension commands are executed."
            );
            body.getStyleClass().add("empty-state-body");
            body.setWrapText(true);
            empty.getChildren().addAll(title, body);
            getChildren().add(empty);
            return;
        }

        ExtensionManifest m = activeDescriptor.manifest();
        var compat = activeDescriptor.compatibility();

        // 1. Overview & Action Controls
        VBox overview = new VBox(10);
        overview.getStyleClass().add("surface-panel");

        StackPane iconBadge = new StackPane(ExtensionCardListCell.iconForExtension(activeDescriptor));
        iconBadge.getStyleClass().add("ext-card-icon-badge");

        Label nameLbl = new Label(m.displayName() + "  v" + m.version());
        nameLbl.getStyleClass().add("welcome-heading");
        nameLbl.setWrapText(true);

        Label subLbl = new Label(
            m.extensionId() + "  ·  Publisher: " + m.publisher()
                + (m.license() != null ? "  ·  License: " + m.license() : "")
        );
        subLbl.getStyleClass().add("recent-entry-path");
        subLbl.setWrapText(true);

        HBox titleRow = new HBox(12, iconBadge, new VBox(2, nameLbl, subLbl));
        titleRow.setAlignment(Pos.CENTER_LEFT);

        FlowPane statusPills = new FlowPane(6, 6);
        Label statePill = new Label("State: " + compat.state().displayLabel());
        statePill.getStyleClass().addAll("ext-pill", ExtensionCardListCell.styleClassForState(compat.state()));
        Label catPill = new Label("Category: " + compat.primaryCategory().displayLabel());
        catPill.getStyleClass().addAll("ext-pill", ExtensionCardListCell.styleClassForState(compat.state()));
        Label srcPill = new Label("Source: " + activeDescriptor.installationSource().displayLabel());
        srcPill.getStyleClass().add("ext-pill");
        statusPills.getChildren().addAll(statePill, catPill, srcPill);

        if (activeDescriptor.duplicateVersion()) {
            Label dupPill = new Label(
                "Multiple Versions Found: " + String.join(", ", activeDescriptor.duplicateVersions()));
            dupPill.getStyleClass().addAll("ext-pill", "ext-badge-host");
            statusPills.getChildren().add(dupPill);
        }

        Label descLbl = new Label(m.description().isBlank()
            ? "No description provided in package manifest."
            : m.description());
        descLbl.getStyleClass().add("empty-state-body");
        descLbl.setWrapText(true);

        FlowPane functionalActions = new FlowPane(8, 8);
        Button copyIdBtn = actionBtn("Copy Extension ID", Codicons.CLIPPY, () -> copyToClipboard(m.extensionId()));
        Button inspectManifestBtn = actionBtn(
            showManifestRaw ? "Hide Manifest JSON" : "Inspect Manifest",
            Codicons.FILE_CODE,
            () -> {
                showManifestRaw = !showManifestRaw;
                render();
            }
        );
        Button toggleContribBtn = actionBtn(
            showContributionDetails ? "Hide Contribution Details" : "View Contribution Details",
            Codicons.SYMBOL_STRUCTURE,
            () -> {
                showContributionDetails = !showContributionDetails;
                render();
            }
        );
        Button revealDirBtn = actionBtn(
            "Reveal Local Extension Directory",
            Codicons.FOLDER_OPENED,
            () -> revealLocalPath(activeDescriptor.localPath())
        );
        revealDirBtn.setDisable(activeDescriptor.localPath() == null || !Files.exists(activeDescriptor.localPath()));

        String validRepoUrl = ExtensionCompatibilityAnalyzer.validateExternalUrlString(m.repositoryUrl());
        String validHomeUrl = ExtensionCompatibilityAnalyzer.validateExternalUrlString(m.homepageUrl());
        String targetExternalUrl = validRepoUrl != null ? validRepoUrl : validHomeUrl;
        Button openRepoBtn = actionBtn(
            validRepoUrl != null ? "Open Repository Link" : "Open Homepage Link",
            Codicons.LINK_EXTERNAL,
            () -> openValidatedUrl(targetExternalUrl)
        );
        openRepoBtn.setDisable(targetExternalUrl == null);

        Button refreshBtn = actionBtn("Refresh Metadata", Codicons.REFRESH, onRefreshRequested);

        functionalActions.getChildren().addAll(
            copyIdBtn, inspectManifestBtn, toggleContribBtn, revealDirBtn, openRepoBtn, refreshBtn
        );

        FlowPane runtimePendingRow = new FlowPane(8, 8);
        runtimePendingRow.getChildren().addAll(
            disabledRuntimeButton("Install (Milestone 06)"),
            disabledRuntimeButton("Import Resources (Milestone 06)"),
            disabledRuntimeButton("Activate Host (Pending)")
        );

        overview.getChildren().addAll(
            titleRow, statusPills, descLbl, functionalActions, runtimePendingRow
        );
        getChildren().add(overview);

        // 2. Compatibility Analysis
        VBox compatCard = new VBox(8);
        compatCard.getStyleClass().add("surface-panel");
        Label compatTitle = new Label("Compatibility Classification & Rationale");
        compatTitle.getStyleClass().add("section-heading");

        Label explanationLbl = new Label(compat.explanation());
        explanationLbl.getStyleClass().add("empty-state-body");
        explanationLbl.setWrapText(true);

        StringBuilder reqs = new StringBuilder();
        if (!compat.detectedRequirements().isEmpty()) {
            reqs.append("Detected Requirements:\n");
            for (String d : compat.detectedRequirements()) {
                reqs.append("  • ").append(d).append('\n');
            }
        }
        if (!compat.inferredRequirements().isEmpty()) {
            reqs.append("Inferred Runtime / Import Notes:\n");
            for (String inf : compat.inferredRequirements()) {
                reqs.append("  • ").append(inf).append('\n');
            }
        }
        Label reqsLbl = new Label(reqs.toString().trim());
        reqsLbl.getStyleClass().add("recent-entry-path");
        reqsLbl.setWrapText(true);
        compatCard.getChildren().addAll(compatTitle, explanationLbl, reqsLbl);
        getChildren().add(compatCard);

        // 3. Manifest & Entry Points Metadata
        VBox metaCard = new VBox(6);
        metaCard.getStyleClass().add("surface-panel");
        Label metaTitle = new Label("Technical Manifest Metadata");
        metaTitle.getStyleClass().add("section-heading");

        StringBuilder metaText = new StringBuilder();
        metaText.append("Local Path: ").append(
            activeDescriptor.localPath() != null ? activeDescriptor.localPath() : "Unavailable").append('\n');
        metaText.append("Engines: ").append(
            m.engines().isEmpty() ? "Unspecified" : m.engines().toString()).append('\n');
        metaText.append("Repository: ").append(
            validRepoUrl != null ? validRepoUrl : "None declared").append('\n');
        metaText.append("Homepage: ").append(
            validHomeUrl != null ? validHomeUrl : "None declared").append('\n');
        metaText.append("Executable Entry Points: ");
        if (!m.hasExecutableEntryPoint()) {
            metaText.append("None (pure declarative or CLI-only)");
        } else {
            metaText.append("main=").append(nonNullDash(m.mainEntryPoint()))
                .append(", browser=").append(nonNullDash(m.browserEntryPoint()));
        }
        metaText.append('\n');
        metaText.append("Activation Events: ").append(
            m.activationEvents().isEmpty() ? "None" : String.join(", ", m.activationEvents())).append('\n');
        metaText.append("Dependencies: ").append(
            m.extensionDependencies().isEmpty() ? "None" : String.join(", ", m.extensionDependencies())).append('\n');
        metaText.append("Extension Pack: ").append(
            m.extensionPack().isEmpty() ? "None" : String.join(", ", m.extensionPack()));

        if (!m.validationErrors().isEmpty()) {
            metaText.append("\nValidation Errors: ").append(String.join("; ", m.validationErrors()));
        }
        if (!m.validationWarnings().isEmpty()) {
            metaText.append("\nValidation Warnings: ").append(String.join("; ", m.validationWarnings()));
        }

        Label metaBody = new Label(metaText.toString());
        metaBody.getStyleClass().add("empty-state-body");
        metaBody.setWrapText(true);
        metaCard.getChildren().addAll(metaTitle, metaBody);
        getChildren().add(metaCard);

        // 4. Detected Contribution Details
        if (showContributionDetails) {
            VBox contribCard = new VBox(8);
            contribCard.getStyleClass().add("surface-panel");
            Label contribTitle = new Label(
                "Detected Contribution Points (" + m.detectedContributionPoints().size() + ")");
            contribTitle.getStyleClass().add("section-heading");

            if (m.detectedContributionPoints().isEmpty()) {
                Label none = new Label("No `contributes` entries declared in package.json.");
                none.getStyleClass().add("empty-state-body");
                contribCard.getChildren().addAll(contribTitle, none);
            } else {
                FlowPane chips = new FlowPane(6, 6);
                for (String pt : m.detectedContributionPoints()) {
                    Label chip = new Label(pt);
                    chip.getStyleClass().addAll("ext-pill", "ext-badge-manifest");
                    chips.getChildren().add(chip);
                }
                StringBuilder summaryText = new StringBuilder();
                for (ExtensionContribution item : m.contributionSummaries()) {
                    summaryText.append("• ")
                        .append(item.contributionPoint())
                        .append(" [").append(item.kind().name()).append(", ")
                        .append(item.itemCount()).append(" item(s)]");
                    if (!item.summaryItems().isEmpty()) {
                        summaryText.append(": ").append(String.join(", ", item.summaryItems()));
                    }
                    summaryText.append('\n');
                }
                Label summaryLbl = new Label(summaryText.toString().trim());
                summaryLbl.getStyleClass().add("recent-entry-path");
                summaryLbl.setWrapText(true);
                contribCard.getChildren().addAll(contribTitle, chips, summaryLbl);
            }
            getChildren().add(contribCard);
        }

        // 5. Inspect Manifest Raw Preview (read-only)
        if (showManifestRaw) {
            VBox rawCard = new VBox(8);
            rawCard.getStyleClass().add("surface-panel");
            Label rawTitle = new Label("Read-Only Manifest JSON Inspector");
            rawTitle.getStyleClass().add("section-heading");

            TextArea previewArea = new TextArea(loadReadOnlyManifestText(activeDescriptor));
            previewArea.getStyleClass().add("ext-manifest-code");
            previewArea.setEditable(false);
            previewArea.setWrapText(false);
            previewArea.setPrefRowCount(14);
            VBox.setVgrow(previewArea, Priority.ALWAYS);
            rawCard.getChildren().addAll(rawTitle, previewArea);
            getChildren().add(rawCard);
        }
    }

    private VBox buildVsixSummaryPanel(VsixInspectionService.VsixInspectionReport report) {
        VBox box = new VBox(6);
        box.getStyleClass().add("surface-panel");
        Label title = new Label("Safe VSIX Archive Inspection Report");
        title.getStyleClass().add("section-heading");

        StringBuilder sb = new StringBuilder();
        sb.append("Archive: ").append(report.vsixPath()).append('\n');
        sb.append("Package Size: ").append(formatBytes(report.packageSizeBytes()))
            .append("  ·  Entries Scanned: ").append(report.entryCount())
            .append("  ·  Uncompressed Declared: ").append(formatBytes(report.totalDeclaredUncompressedBytes()))
            .append('\n');
        if (!report.executableArtifacts().isEmpty()) {
            sb.append("Executable / Binary Artifacts Detected: ")
                .append(String.join(", ", report.executableArtifacts())).append('\n');
        }
        if (!report.securityWarnings().isEmpty()) {
            sb.append("Security Inspection Notes:\n");
            for (String w : report.securityWarnings()) {
                sb.append("  • ").append(w).append('\n');
            }
        }
        Label body = new Label(sb.toString().trim());
        body.getStyleClass().add("recent-entry-path");
        body.setWrapText(true);
        box.getChildren().addAll(title, body);
        return box;
    }

    private Button actionBtn(String label, Codicons icon, Runnable action) {
        Button btn = new Button(label);
        btn.setGraphic(new FontIcon(icon));
        btn.getStyleClass().add("secondary-button");
        btn.setPadding(new Insets(5, 10, 5, 10));
        btn.setOnAction(e -> action.run());
        return btn;
    }

    private static Button disabledRuntimeButton(String label) {
        Button btn = new Button(label);
        btn.getStyleClass().add("header-action-button");
        btn.setDisable(true);
        return btn;
    }

    private void copyToClipboard(String extensionId) {
        ClipboardContent content = new ClipboardContent();
        content.putString(extensionId);
        Clipboard.getSystemClipboard().setContent(content);
        notificationService.notify(
            NotificationService.Level.INFO,
            "Copied extension ID to clipboard: " + extensionId
        );
    }

    private void revealLocalPath(Path localPath) {
        if (localPath == null || !Files.exists(localPath)) {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Extension path does not exist on disk."
            );
            return;
        }
        Path target = Files.isDirectory(localPath) ? localPath : localPath.getParent();
        if (target == null || !Desktop.isDesktopSupported()) {
            notificationService.notify(
                NotificationService.Level.INFO,
                "Extension directory: " + localPath
            );
            return;
        }
        try {
            Desktop.getDesktop().open(target.toFile());
        } catch (IOException | UnsupportedOperationException ex) {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Could not open OS file explorer (" + ex.getMessage() + "). Path: " + target
            );
        }
    }

    private void openValidatedUrl(String validatedUrl) {
        String safe = ExtensionCompatibilityAnalyzer.validateExternalUrlString(validatedUrl);
        if (safe == null) {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Rejected unsafe or malformed external URL."
            );
            return;
        }
        if (!Desktop.isDesktopSupported()) {
            notificationService.notify(NotificationService.Level.INFO, "URL: " + safe);
            return;
        }
        try {
            Desktop.getDesktop().browse(URI.create(safe));
        } catch (IOException | UnsupportedOperationException ex) {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Unable to launch browser (" + ex.getMessage() + "). URL: " + safe
            );
        }
    }

    private String loadReadOnlyManifestText(ExtensionDescriptor descriptor) {
        Path p = descriptor.localPath();
        if (p != null) {
            Path pkgFile = Files.isDirectory(p) ? p.resolve("package.json") : null;
            try {
                if (pkgFile != null && Files.isRegularFile(pkgFile) && Files.size(pkgFile) <= 1024L * 1024L) {
                    return Files.readString(pkgFile, StandardCharsets.UTF_8);
                }
                if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase().endsWith(".vsix")) {
                    try (ZipFile zip = new ZipFile(p.toFile(), StandardCharsets.UTF_8)) {
                        ZipEntry entry = zip.getEntry("extension/package.json");
                        if (entry != null && entry.getSize() <= 1024L * 1024L) {
                            return new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                        }
                    }
                }
            } catch (IOException ex) {
                return "// Error reading manifest read-only: " + ex.getMessage();
            }
        }
        try {
            return PRETTY_JSON.writeValueAsString(descriptor.manifest());
        } catch (IOException ex) {
            return descriptor.manifest().toString();
        }
    }

    private static String nonNullDash(String v) {
        return (v == null || v.isBlank()) ? "none" : v;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
