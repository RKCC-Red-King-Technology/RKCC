package rkcc.studio.ui.extensions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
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
import rkcc.studio.extensions.ExtensionActivationService;
import rkcc.studio.extensions.ExtensionCompatibilityAnalyzer;
import rkcc.studio.extensions.ExtensionContribution;
import rkcc.studio.extensions.ExtensionDependencyResolver;
import rkcc.studio.extensions.ExtensionDescriptor;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionManifest;
import rkcc.studio.extensions.InstalledExtension;
import rkcc.studio.extensions.VsixInspectionService;
import rkcc.studio.services.NotificationService;
import rkcc.studio.ui.theme.ThemeManager;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Scrollable extension details panel presenting overview, installation info & version switching,
 * compatibility classification, granular contributed resources, dependencies, security boundary notes,
 * and state-aware lifecycle actions.
 */
public final class ExtensionDetailsPane extends VBox {

    public interface DetailsActionHandler {
        void onInstallOrImport(ExtensionDescriptor descriptor);

        void onEnable(InstalledExtension extension);

        void onDisable(InstalledExtension extension);

        void onUninstall(InstalledExtension extension);

        void onReinstall(ExtensionDescriptor descriptor, InstalledExtension extension);

        void onSwitchVersion(InstalledExtension extension, String targetVersion);

        void onApplyTheme(String themeId);

        void onRefreshMetadata();
    }

    private static final ObjectMapper PRETTY_JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final NotificationService notificationService;
    private final ExtensionDiscoveryService discoveryService;
    private final DetailsActionHandler actionHandler;

    private ExtensionDescriptor activeDescriptor;
    private VsixInspectionService.VsixInspectionReport latestVsixReport;
    private boolean showManifestRaw = false;
    private boolean showContributionDetails = true;

    public ExtensionDetailsPane(
        NotificationService notificationService,
        Runnable onRefreshRequested
    ) {
        this(notificationService, null, new DetailsActionHandler() {
            @Override
            public void onInstallOrImport(ExtensionDescriptor descriptor) { }

            @Override
            public void onEnable(InstalledExtension extension) { }

            @Override
            public void onDisable(InstalledExtension extension) { }

            @Override
            public void onUninstall(InstalledExtension extension) { }

            @Override
            public void onReinstall(ExtensionDescriptor descriptor, InstalledExtension extension) { }

            @Override
            public void onSwitchVersion(InstalledExtension extension, String targetVersion) { }

            @Override
            public void onApplyTheme(String themeId) { }

            @Override
            public void onRefreshMetadata() {
                onRefreshRequested.run();
            }
        });
    }

    public ExtensionDetailsPane(
        NotificationService notificationService,
        ExtensionDiscoveryService discoveryService,
        DetailsActionHandler actionHandler
    ) {
        super(12);
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.discoveryService = discoveryService;
        this.actionHandler = Objects.requireNonNull(actionHandler, "actionHandler must not be null");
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
                "Select a discovered or installed extension from the list to inspect its manifest, "
                    + "lifecycle & activation status, contributed resources, dependencies, and security warnings.\n\n"
                    + "RKCC Studio supports declarative resources (themes, snippets, language configurations) "
                    + "and safely disables JS Extension Host activation."
            );
            body.getStyleClass().add("empty-state-body");
            body.setWrapText(true);
            empty.getChildren().addAll(title, body);
            getChildren().add(empty);
            return;
        }

        ExtensionManifest m = activeDescriptor.manifest();
        var compat = activeDescriptor.compatibility();
        Optional<InstalledExtension> installedOpt = discoveryService != null
            ? discoveryService.installedRegistry().findById(m.extensionId())
            : Optional.empty();
        InstalledExtension installed = installedOpt.orElse(null);

        // 1. Overview & State-Aware Actions
        VBox overview = new VBox(10);
        overview.getStyleClass().add("surface-panel");

        StackPane iconBadge = new StackPane(ExtensionCardListCell.iconForExtension(activeDescriptor));
        iconBadge.getStyleClass().add("ext-card-icon-badge");

        String shownVer = installed != null ? installed.activeVersion() : m.version();
        Label nameLbl = new Label(m.displayName() + "  v" + shownVer);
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
        if (installed != null) {
            Label lifePill = new Label("Lifecycle: " + installed.lifecycleState().displayLabel());
            lifePill.getStyleClass().addAll("ext-pill", ExtensionCardListCell.styleClassForLifecycle(installed.lifecycleState()));
            Label actPill = new Label("Activation: " + installed.activationStatus().displayLabel());
            actPill.getStyleClass().addAll("ext-pill", ExtensionCardListCell.styleClassForActivation(installed.activationStatus()));
            statusPills.getChildren().addAll(lifePill, actPill);
        } else {
            Label discPill = new Label("Status: Discovered (Not Installed)");
            discPill.getStyleClass().addAll("ext-pill", "ext-badge-neutral");
            statusPills.getChildren().add(discPill);
        }

        Label compatPill = new Label("Compatibility: " + compat.state().displayLabel());
        compatPill.getStyleClass().addAll("ext-pill", ExtensionCardListCell.styleClassForState(compat.state()));
        Label catPill = new Label("Category: " + compat.primaryCategory().displayLabel());
        catPill.getStyleClass().addAll("ext-pill", ExtensionCardListCell.styleClassForState(compat.state()));
        Label srcPill = new Label("Source: " + activeDescriptor.installationSource().displayLabel());
        srcPill.getStyleClass().add("ext-pill");
        statusPills.getChildren().addAll(compatPill, catPill, srcPill);

        if (activeDescriptor.duplicateVersion()) {
            Label dupPill = new Label(
                "Discovered Versions: " + String.join(", ", activeDescriptor.duplicateVersions()));
            dupPill.getStyleClass().addAll("ext-pill", "ext-badge-host");
            statusPills.getChildren().add(dupPill);
        }

        Label descLbl = new Label(m.description().isBlank()
            ? "No description provided in package manifest."
            : m.description());
        descLbl.getStyleClass().add("empty-state-body");
        descLbl.setWrapText(true);

        // Functional Lifecycle Actions
        FlowPane lifecycleRow = new FlowPane(8, 8);
        if (installed == null) {
            boolean hasLocalSource = activeDescriptor.localPath() != null && Files.exists(activeDescriptor.localPath());
            String installLabel = hasLocalSource && Files.isRegularFile(activeDescriptor.localPath())
                ? "Install VSIX into RKCC"
                : "Import into RKCC Studio";
            Button installBtn = new Button(installLabel);
            installBtn.setGraphic(new FontIcon(Codicons.CLOUD_DOWNLOAD));
            installBtn.getStyleClass().add("primary-button");
            installBtn.setDisable(!hasLocalSource);
            installBtn.setOnAction(e -> actionHandler.onInstallOrImport(activeDescriptor));
            lifecycleRow.getChildren().add(installBtn);
        } else {
            if (installed.enabled()) {
                Button disableBtn = actionBtn("Disable", Codicons.DEBUG_PAUSE,
                    () -> actionHandler.onDisable(installed));
                lifecycleRow.getChildren().add(disableBtn);
            } else {
                Button enableBtn = new Button("Enable");
                enableBtn.setGraphic(new FontIcon(Codicons.PLAY));
                enableBtn.getStyleClass().add("primary-button");
                enableBtn.setOnAction(e -> actionHandler.onEnable(installed));
                lifecycleRow.getChildren().add(enableBtn);
            }

            if (discoveryService != null) {
                var extThemes = discoveryService.themeManager().availableThemes().stream()
                    .filter(t -> !t.builtIn() && installed.extensionId().equalsIgnoreCase(t.extensionId()))
                    .toList();
                if (!extThemes.isEmpty() && installed.enabled()) {
                    var targetTheme = extThemes.get(0);
                    boolean isCurrentTheme = targetTheme.themeId()
                        .equalsIgnoreCase(discoveryService.themeManager().activeThemeId());
                    Button applyThemeBtn = actionBtn(
                        isCurrentTheme ? "Revert to Midnight Violet" : "Apply Theme: " + targetTheme.displayName(),
                        Codicons.SYMBOL_COLOR,
                        () -> actionHandler.onApplyTheme(
                            isCurrentTheme ? ThemeManager.DEFAULT_THEME_ID : targetTheme.themeId())
                    );
                    lifecycleRow.getChildren().add(applyThemeBtn);
                }
            }

            if (activeDescriptor.localPath() != null && Files.exists(activeDescriptor.localPath())) {
                Button reinstallBtn = actionBtn("Reinstall / Update", Codicons.REFRESH,
                    () -> actionHandler.onReinstall(activeDescriptor, installed));
                lifecycleRow.getChildren().add(reinstallBtn);
            }

            Button uninstallBtn = actionBtn("Uninstall", Codicons.TRASH,
                () -> actionHandler.onUninstall(installed));
            lifecycleRow.getChildren().add(uninstallBtn);
        }

        if (m.hasExecutableEntryPoint() || compat.state() == rkcc.studio.extensions.ExtensionStatus.CompatibilityState.REQUIRES_HOST) {
            Button hostPendingBtn = new Button("JS Extension Host (Unsupported / Pending)");
            hostPendingBtn.getStyleClass().add("header-action-button");
            hostPendingBtn.setDisable(true);
            lifecycleRow.getChildren().add(hostPendingBtn);
        }

        // Utility Inspection Actions
        FlowPane utilityActions = new FlowPane(8, 8);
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
            showContributionDetails ? "Hide Resources" : "View Resources",
            Codicons.SYMBOL_STRUCTURE,
            () -> {
                showContributionDetails = !showContributionDetails;
                render();
            }
        );
        Path dirToReveal = installed != null ? installed.packageDirectory() : activeDescriptor.localPath();
        Button revealDirBtn = actionBtn(
            installed != null ? "Reveal Installed Directory" : "Reveal Local Directory",
            Codicons.FOLDER_OPENED,
            () -> revealLocalPath(dirToReveal)
        );
        revealDirBtn.setDisable(dirToReveal == null || !Files.exists(dirToReveal));

        String validRepoUrl = ExtensionCompatibilityAnalyzer.validateExternalUrlString(m.repositoryUrl());
        String validHomeUrl = ExtensionCompatibilityAnalyzer.validateExternalUrlString(m.homepageUrl());
        String targetExternalUrl = validRepoUrl != null ? validRepoUrl : validHomeUrl;
        Button openRepoBtn = actionBtn(
            validRepoUrl != null ? "Open Repository Link" : "Open Homepage Link",
            Codicons.LINK_EXTERNAL,
            () -> openValidatedUrl(targetExternalUrl)
        );
        openRepoBtn.setDisable(targetExternalUrl == null);

        Button refreshBtn = actionBtn("Refresh Metadata", Codicons.REFRESH, actionHandler::onRefreshMetadata);
        utilityActions.getChildren().addAll(
            copyIdBtn, inspectManifestBtn, toggleContribBtn, revealDirBtn, openRepoBtn, refreshBtn
        );

        overview.getChildren().addAll(titleRow, statusPills, descLbl, lifecycleRow, utilityActions);
        getChildren().add(overview);

        // 2. Installation Information & Installed Versions
        if (installed != null) {
            getChildren().add(buildInstallationInfoCard(installed));
        }

        // 3. Compatibility Classification & Rationale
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

        // 4. Contributed Resources & Support Status
        if (showContributionDetails) {
            getChildren().add(buildContributionsCard(m, installed));
        }

        // 5. Dependencies & Extension Pack Card
        getChildren().add(buildDependencyCard(m));

        // 6. Security & Manifest Boundary Card
        getChildren().add(buildSecurityAndMetaCard(m, installed, validRepoUrl, validHomeUrl));

        // 7. Read-Only Manifest JSON Inspector
        if (showManifestRaw) {
            VBox rawCard = new VBox(8);
            rawCard.getStyleClass().add("surface-panel");
            Label rawTitle = new Label("Read-Only Manifest JSON Inspector");
            rawTitle.getStyleClass().add("section-heading");

            TextArea previewArea = new TextArea(loadReadOnlyManifestText(activeDescriptor, installed));
            previewArea.getStyleClass().add("ext-manifest-code");
            previewArea.setEditable(false);
            previewArea.setWrapText(false);
            previewArea.setPrefRowCount(14);
            VBox.setVgrow(previewArea, Priority.ALWAYS);
            rawCard.getChildren().addAll(rawTitle, previewArea);
            getChildren().add(rawCard);
        }
    }

    private VBox buildInstallationInfoCard(InstalledExtension installed) {
        VBox box = new VBox(8);
        box.getStyleClass().add("surface-panel");
        Label title = new Label("Installation & Version Management");
        title.getStyleClass().add("section-heading");

        Label details = new Label(
            "Lifecycle State: " + installed.lifecycleState().displayLabel()
                + "  ·  Activation: " + installed.activationStatus().displayLabel()
                + "\nActive Version: v" + installed.activeVersion()
                + "  ·  Source: " + installed.installationSource().displayLabel()
                + "\nInstalled Directory: " + installed.packageDirectory()
                + "\nInstalled At: " + nonNullDash(installed.installedAt())
                + "  ·  Updated At: " + nonNullDash(installed.updatedAt())
                + "\nActivated Counts: Themes=" + installed.resourceCounts().themes()
                + ", Snippets=" + installed.resourceCounts().snippets()
                + ", Languages=" + installed.resourceCounts().languages()
                + ", Grammars (metadata)=" + installed.resourceCounts().grammars()
        );
        details.getStyleClass().add("recent-entry-path");
        details.setWrapText(true);
        box.getChildren().addAll(title, details);

        if (installed.installedVersions().size() > 1) {
            ComboBox<String> versionCombo = new ComboBox<>(
                FXCollections.observableArrayList(installed.installedVersions()));
            versionCombo.getStyleClass().add("studio-combo");
            versionCombo.getSelectionModel().select(installed.activeVersion());

            Button switchBtn = actionBtn("Switch Active Version", Codicons.VERSIONS, () -> {
                String chosen = versionCombo.getValue();
                if (chosen != null && !chosen.equals(installed.activeVersion())) {
                    actionHandler.onSwitchVersion(installed, chosen);
                }
            });
            HBox verRow = new HBox(8, new Label("Installed Versions:"), versionCombo, switchBtn);
            verRow.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(verRow);
        }
        return box;
    }

    private VBox buildContributionsCard(ExtensionManifest m, InstalledExtension installed) {
        VBox contribCard = new VBox(8);
        contribCard.getStyleClass().add("surface-panel");
        Label contribTitle = new Label(
            "Contributed Resources & Support Status (" + m.detectedContributionPoints().size() + ")");
        contribTitle.getStyleClass().add("section-heading");

        if (m.detectedContributionPoints().isEmpty()) {
            Label none = new Label("No `contributes` entries declared in package.json.");
            none.getStyleClass().add("empty-state-body");
            contribCard.getChildren().addAll(contribTitle, none);
            return contribCard;
        }

        FlowPane chips = new FlowPane(6, 6);
        for (String pt : m.detectedContributionPoints()) {
            Label chip = new Label(pt);
            chip.getStyleClass().addAll("ext-pill", "ext-badge-manifest");
            chips.getChildren().add(chip);
        }

        StringBuilder summaryText = new StringBuilder();
        if (installed != null && discoveryService != null) {
            List<ExtensionActivationService.ContributedResourceDetail> rows =
                discoveryService.activationService().resourceDetailsFor(installed);
            for (var r : rows) {
                summaryText.append("• [").append(r.activationStatus()).append("] ")
                    .append(r.resourceType()).append(": ").append(r.resourceName())
                    .append(" (Lang: ").append(r.associatedLanguage())
                    .append(", Support: ").append(r.supportStatus()).append(")");
                if (!r.notes().isBlank()) {
                    summaryText.append("\n    ").append(r.notes());
                }
                summaryText.append('\n');
            }
        } else {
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
        }

        Label summaryLbl = new Label(summaryText.toString().trim());
        summaryLbl.getStyleClass().add("recent-entry-path");
        summaryLbl.setWrapText(true);
        contribCard.getChildren().addAll(contribTitle, chips, summaryLbl);
        return contribCard;
    }

    private VBox buildDependencyCard(ExtensionManifest m) {
        VBox depBox = new VBox(6);
        depBox.getStyleClass().add("surface-panel");
        Label title = new Label("Dependencies & Extension Pack Analysis");
        title.getStyleClass().add("section-heading");

        ExtensionDependencyResolver resolver = discoveryService != null
            ? discoveryService.dependencyResolver()
            : new ExtensionDependencyResolver();
        var installedIds = discoveryService != null
            ? discoveryService.installedRegistry().installedIds()
            : java.util.Set.<String>of();
        var depGraph = discoveryService != null
            ? discoveryService.installedRegistry().dependencyGraph()
            : java.util.Map.<String, List<String>>of();

        var report = resolver.analyze(m, installedIds, depGraph);
        StringBuilder sb = new StringBuilder();
        sb.append("Required Dependencies: ")
            .append(report.requiredDependencies().isEmpty()
                ? "None" : String.join(", ", report.requiredDependencies())).append('\n');
        if (!report.missingDependencies().isEmpty()) {
            sb.append("Missing Dependencies (not downloaded automatically): ")
                .append(String.join(", ", report.missingDependencies())).append('\n');
        }
        sb.append("Extension Pack Members: ")
            .append(report.packMembers().isEmpty()
                ? "None" : String.join(", ", report.packMembers())).append('\n');
        if (!report.circularCycles().isEmpty()) {
            sb.append("Circular Dependency Detected: ")
                .append(String.join(" -> ", report.circularCycles().get(0))).append('\n');
        }
        for (String w : report.warnings()) {
            sb.append("• ").append(w).append('\n');
        }

        Label body = new Label(sb.toString().trim());
        body.getStyleClass().add("recent-entry-path");
        body.setWrapText(true);
        depBox.getChildren().addAll(title, body);
        return depBox;
    }

    private VBox buildSecurityAndMetaCard(
        ExtensionManifest m,
        InstalledExtension installed,
        String validRepoUrl,
        String validHomeUrl
    ) {
        VBox metaCard = new VBox(6);
        metaCard.getStyleClass().add("surface-panel");
        Label metaTitle = new Label("Security Boundary & Technical Metadata");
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
        metaText.append("Executable Entry Points (Never Executed): ");
        if (!m.hasExecutableEntryPoint()) {
            metaText.append("None");
        } else {
            metaText.append("main=").append(nonNullDash(m.mainEntryPoint()))
                .append(", browser=").append(nonNullDash(m.browserEntryPoint()));
        }
        metaText.append('\n');
        metaText.append("Activation Events (Blocked): ").append(
            m.activationEvents().isEmpty() ? "None" : String.join(", ", m.activationEvents()));

        if (installed != null && !installed.warnings().isEmpty()) {
            metaText.append("\nInstallation / Security Warnings:");
            for (String w : installed.warnings()) {
                metaText.append("\n  • ").append(w);
            }
        }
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
        return metaCard;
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

    private String loadReadOnlyManifestText(ExtensionDescriptor descriptor, InstalledExtension installed) {
        Path p = installed != null ? installed.packageDirectory() : descriptor.localPath();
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
