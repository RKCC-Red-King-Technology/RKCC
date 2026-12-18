package rkcc.studio.ui.extensions;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.extensions.InstalledExtension;
import rkcc.studio.extensions.SemVerComparator;
import rkcc.studio.marketplace.MarketplaceModels;
import rkcc.studio.marketplace.MarketplaceTargetPlatform;
import rkcc.studio.services.NotificationService;

import java.awt.Desktop;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Full-featured Open VSX extension details pane rendering Overview, sanitized README, Changelog,
 * Versions, Compatibility breakdown, Dependencies, target/version pickers, progress tracking,
 * and synchronized install/lifecycle actions.
 */
public final class MarketplaceDetailsPane extends VBox {

    public interface ActionHandler {
        void onVersionOrPlatformSelected(
            MarketplaceModels.ExtensionId id,
            String version,
            MarketplaceTargetPlatform platform
        );

        void onInstallOrUpdate(
            MarketplaceModels.ExtensionSummary summary,
            String version,
            MarketplaceTargetPlatform platform
        );

        void onCancelInstall(MarketplaceModels.ExtensionId id);

        void onEnable(InstalledExtension installed);

        void onDisable(InstalledExtension installed);

        void onUninstall(InstalledExtension installed);

        void onSwitchInstalledVersion(InstalledExtension installed, String version);

        void onRetryDetails(MarketplaceModels.ExtensionId id);
    }

    private final NotificationService notificationService;
    private final MarketplaceIconLoader iconLoader;
    private final ActionHandler actionHandler;

    private MarketplaceModels.ExtensionSummary currentSummary;
    private MarketplaceModels.ExtensionDetails currentDetails;
    private MarketplaceModels.CompatibilityAssessment inspectedCompatibility;
    private boolean loadingDetails = false;
    private String errorText = "";

    private final TabPane tabPane = new TabPane();
    private final Tab overviewTab = new Tab("Overview");
    private final Tab readmeTab = new Tab("README");
    private final Tab changelogTab = new Tab("Changelog");
    private final Tab versionsTab = new Tab("Versions");
    private final Tab compatibilityTab = new Tab("Compatibility");
    private final Tab dependenciesTab = new Tab("Dependencies");

    private final VBox headerArea = new VBox(8);
    private final VBox controlsArea = new VBox(8);
    private final VBox progressArea = new VBox(4);
    private final ProgressBar installBar = new ProgressBar(0);
    private final Label progressStatusLabel = new Label("");
    private final Button cancelInstallBtn = new Button("Cancel");

    private boolean updatingPickers = false;

    public MarketplaceDetailsPane(
        NotificationService notificationService,
        MarketplaceIconLoader iconLoader,
        ActionHandler actionHandler
    ) {
        super(10);
        this.notificationService = Objects.requireNonNull(notificationService, "notificationService must not be null");
        this.iconLoader = Objects.requireNonNull(iconLoader, "iconLoader must not be null");
        this.actionHandler = Objects.requireNonNull(actionHandler, "actionHandler must not be null");

        getStyleClass().add("extension-details-pane");
        setPadding(new Insets(14));

        tabPane.getStyleClass().add("compiler-explorer-tabs");
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.getTabs().setAll(overviewTab, readmeTab, changelogTab, versionsTab, compatibilityTab, dependenciesTab);
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        installBar.getStyleClass().add("ext-progress-bar");
        installBar.setMaxWidth(Double.MAX_VALUE);
        progressStatusLabel.getStyleClass().add("empty-state-body");
        progressStatusLabel.setWrapText(true);
        cancelInstallBtn.getStyleClass().add("secondary-button");
        cancelInstallBtn.setGraphic(new FontIcon(Codicons.DEBUG_STOP));
        HBox progRow = new HBox(8, installBar, cancelInstallBtn);
        progRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(installBar, Priority.ALWAYS);
        progressArea.getChildren().setAll(progressStatusLabel, progRow);
        progressArea.setVisible(false);
        progressArea.setManaged(false);

        showEmpty();
    }

    public void showEmpty() {
        this.currentSummary = null;
        this.currentDetails = null;
        this.inspectedCompatibility = null;
        this.loadingDetails = false;
        this.errorText = "";
        progressArea.setVisible(false);
        progressArea.setManaged(false);

        Label title = new Label("Marketplace Extension Inspector");
        title.getStyleClass().add("section-heading");
        Label body = new Label(
            "Select an extension from search results or Updates to inspect live Open VSX metadata, "
                + "README & Changelog documentation, target platforms, historical versions, dependencies, "
                + "and verified compatibility before installation."
        );
        body.getStyleClass().add("empty-state-body");
        body.setWrapText(true);
        getChildren().setAll(title, body);
    }

    public void showLoading(MarketplaceModels.ExtensionSummary summary, InstalledExtension installedOrNull) {
        this.currentSummary = summary;
        this.currentDetails = null;
        this.loadingDetails = true;
        this.errorText = "";
        this.inspectedCompatibility = null;
        rebuild(installedOrNull);
    }

    public void showError(
        MarketplaceModels.ExtensionSummary summary,
        String errorMessage,
        InstalledExtension installedOrNull
    ) {
        this.currentSummary = summary;
        this.loadingDetails = false;
        this.errorText = errorMessage == null ? "Unable to load extension metadata." : errorMessage;
        rebuild(installedOrNull);
    }

    public void showDetails(
        MarketplaceModels.ExtensionDetails details,
        InstalledExtension installedOrNull,
        MarketplaceModels.CompatibilityAssessment inspectedOrNull
    ) {
        this.currentDetails = Objects.requireNonNull(details, "details must not be null");
        this.currentSummary = details.summary();
        this.loadingDetails = false;
        this.errorText = "";
        this.inspectedCompatibility = inspectedOrNull;
        rebuild(installedOrNull);
    }

    public void updateProgress(
        MarketplaceModels.OperationProgress progress,
        InstalledExtension installedOrNull
    ) {
        if (currentSummary == null || progress == null
            || !currentSummary.id().canonicalId().equalsIgnoreCase(progress.extensionId())) {
            return;
        }
        boolean active = progress.state().busy() || progress.state() == MarketplaceModels.OperationState.INSTALLING
            || progress.state() == MarketplaceModels.OperationState.ACTIVATING_RESOURCES;
        progressArea.setVisible(active);
        progressArea.setManaged(active);
        progressStatusLabel.setText(progress.message());
        installBar.setProgress(progress.fractionOrIndeterminate());
        cancelInstallBtn.setDisable(!progress.cancellable());
        cancelInstallBtn.setOnAction(e -> actionHandler.onCancelInstall(currentSummary.id()));
        if (!active && currentDetails != null) {
            rebuild(installedOrNull);
        }
    }

    private void rebuild(InstalledExtension installed) {
        if (currentSummary == null) {
            showEmpty();
            return;
        }

        headerArea.getChildren().clear();
        controlsArea.getChildren().clear();

        MarketplaceModels.ExtensionSummary sum = currentSummary;
        MarketplaceModels.ExtensionVersion selVer = currentDetails != null ? currentDetails.selectedVersion() : null;

        // 1. Header
        StackPane iconBadge = new StackPane(MarketplaceIconLoader.createFallbackIcon(40));
        iconBadge.getStyleClass().add("ext-detail-icon-badge");
        String iconUrl = selVer != null && !selVer.assets().iconUrl().isBlank()
            ? selVer.assets().iconUrl() : sum.iconUrl();
        iconBadge.setUserData(iconUrl);
        if (!iconUrl.isBlank()) {
            iconLoader.loadIconAsync(iconUrl, 40, iv -> {
                if (iconUrl.equals(iconBadge.getUserData())) {
                    iconBadge.getChildren().setAll(iv);
                }
            });
        }

        Label titleLbl = new Label(sum.displayName() + "  v" + (selVer != null && !selVer.version().isBlank()
            ? selVer.version() : sum.version()));
        titleLbl.getStyleClass().add("ext-detail-title");
        titleLbl.setWrapText(true);

        String subLine = sum.id().canonicalId() + " · Publisher: " + sum.id().namespace()
            + (sum.verifiedPublisher() ? " (Namespace Verified on Open VSX)" : " (Unverified Namespace)");
        Label subLbl = new Label(subLine);
        subLbl.getStyleClass().add("ext-detail-meta");
        subLbl.setWrapText(true);

        String statsLine = "Downloads: " + MarketplaceCardListCell.formatCompactCount(sum.downloadCount())
            + "  ·  Rating: " + (sum.averageRating() != null
                ? String.format(Locale.US, "★ %.1f (%d)", sum.averageRating(), sum.reviewCount() != null ? sum.reviewCount() : 0)
                : "Not rated")
            + "  ·  License: " + (selVer != null && !selVer.license().isBlank() ? selVer.license() : "Unspecified");
        Label statsLbl = new Label(statsLine);
        statsLbl.getStyleClass().add("ext-card-meta");
        statsLbl.setWrapText(true);

        VBox titleCol = new VBox(3, titleLbl, subLbl, statsLbl);
        HBox.setHgrow(titleCol, Priority.ALWAYS);
        HBox headerRow = new HBox(12, iconBadge, titleCol);
        headerRow.setAlignment(Pos.TOP_LEFT);
        headerArea.getChildren().add(headerRow);

        FlowPane headerBadges = new FlowPane(6, 5);
        MarketplaceModels.CompatibilityAssessment effectiveCompat = inspectedCompatibility != null
            ? inspectedCompatibility
            : sum.preliminaryCompatibility();
        Label compatPill = new Label(effectiveCompat.level().displayLabel());
        compatPill.getStyleClass().addAll("ext-pill", badgeForCompat(effectiveCompat.level()));
        headerBadges.getChildren().add(compatPill);

        if (installed != null) {
            Label instPill = new Label(
                "Installed: v" + installed.activeVersion() + " (" + installed.lifecycleState().displayLabel() + ")"
            );
            instPill.getStyleClass().addAll("ext-pill", "ext-badge-import");
            headerBadges.getChildren().add(instPill);
        } else {
            Label notInst = new Label("Not Installed");
            notInst.getStyleClass().addAll("ext-pill", "ext-badge-neutral");
            headerBadges.getChildren().add(notInst);
        }

        if (selVer != null && selVer.preRelease()) {
            Label prePill = new Label("Pre-release");
            prePill.getStyleClass().addAll("ext-pill", "ext-badge-host");
            headerBadges.getChildren().add(prePill);
        }
        if (currentDetails != null && currentDetails.fromCache()) {
            Label cachePill = new Label("Cached Result");
            cachePill.getStyleClass().addAll("ext-pill", "ext-badge-neutral");
            headerBadges.getChildren().add(cachePill);
        }
        headerArea.getChildren().add(headerBadges);

        if (sum.deprecated()) {
            Label depWarn = new Label("Publisher marked this extension deprecated"
                + (!sum.replacementId().isBlank() ? ". Suggested replacement: " + sum.replacementId() : "."));
            depWarn.getStyleClass().addAll("ext-pill", "ext-badge-invalid");
            depWarn.setWrapText(true);
            headerArea.getChildren().add(depWarn);
        }

        if (!errorText.isBlank()) {
            Label errLabel = new Label("Registry Warning: " + errorText);
            errLabel.getStyleClass().addAll("ext-pill", "ext-badge-invalid");
            errLabel.setWrapText(true);
            Button retryBtn = new Button("Retry Metadata");
            retryBtn.getStyleClass().add("secondary-button");
            retryBtn.setOnAction(e -> actionHandler.onRetryDetails(sum.id()));
            controlsArea.getChildren().addAll(errLabel, retryBtn);
        }

        // 2. Version, Target Platform & Actions Row
        String selectedVersionStr = selVer != null && !selVer.version().isBlank() ? selVer.version() : sum.version();
        MarketplaceTargetPlatform selectedTarget = selVer != null ? selVer.targetPlatform() : sum.targetPlatform();
        MarketplaceTargetPlatform hostPlatform = MarketplaceTargetPlatform.detectHostPlatform();

        ComboBox<String> verCombo = new ComboBox<>();
        verCombo.getStyleClass().add("studio-combo");
        List<String> verList = currentDetails != null && !currentDetails.versions().isEmpty()
            ? currentDetails.versions().stream().map(MarketplaceModels.ExtensionVersion::version).toList()
            : List.of(selectedVersionStr);
        verCombo.setItems(FXCollections.observableArrayList(verList));
        verCombo.setValue(selectedVersionStr);

        ComboBox<MarketplaceTargetPlatform> targetCombo = new ComboBox<>();
        targetCombo.getStyleClass().add("studio-combo");
        List<MarketplaceTargetPlatform> targetList = currentDetails != null && !currentDetails.availablePlatforms().isEmpty()
            ? currentDetails.availablePlatforms()
            : List.of(selectedTarget);
        targetCombo.setItems(FXCollections.observableArrayList(targetList));
        targetCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(MarketplaceTargetPlatform tp) {
                return tp == null ? "" : tp.displayName() + (tp.isCompatibleWithHost(hostPlatform) ? "" : " [Incompatible]");
            }

            @Override
            public MarketplaceTargetPlatform fromString(String s) {
                return null;
            }
        });
        targetCombo.setValue(selectedTarget);

        updatingPickers = true;
        verCombo.setOnAction(e -> {
            if (!updatingPickers && verCombo.getValue() != null) {
                actionHandler.onVersionOrPlatformSelected(sum.id(), verCombo.getValue(), targetCombo.getValue());
            }
        });
        targetCombo.setOnAction(e -> {
            if (!updatingPickers && targetCombo.getValue() != null) {
                actionHandler.onVersionOrPlatformSelected(sum.id(), verCombo.getValue(), targetCombo.getValue());
            }
        });
        updatingPickers = false;

        boolean targetCompatible = selectedTarget.isCompatibleWithHost(hostPlatform);
        boolean hasUpdate = installed != null && !selectedVersionStr.isBlank()
            && SemVerComparator.INSTANCE.compare(selectedVersionStr, installed.activeVersion()) > 0;
        boolean sameInstalledVersion = installed != null && selectedVersionStr.equals(installed.activeVersion());

        FlowPane actionButtons = new FlowPane(6, 6);
        if (installed == null || hasUpdate || !sameInstalledVersion) {
            String btnText = installed == null ? "Download & Install"
                : (hasUpdate ? "Update to v" + selectedVersionStr : "Install v" + selectedVersionStr);
            Button installBtn = new Button(btnText);
            installBtn.getStyleClass().add("primary-button");
            installBtn.setGraphic(new FontIcon(Codicons.CLOUD_DOWNLOAD));
            installBtn.setDisable(!targetCompatible);
            installBtn.setOnAction(e -> actionHandler.onInstallOrUpdate(sum, verCombo.getValue(), targetCombo.getValue()));
            actionButtons.getChildren().add(installBtn);
        }

        if (installed != null) {
            if (installed.enabled()) {
                Button disableBtn = new Button("Disable");
                disableBtn.getStyleClass().add("secondary-button");
                disableBtn.setOnAction(e -> actionHandler.onDisable(installed));
                actionButtons.getChildren().add(disableBtn);
            } else {
                Button enableBtn = new Button("Enable");
                enableBtn.getStyleClass().add("secondary-button");
                enableBtn.setOnAction(e -> actionHandler.onEnable(installed));
                actionButtons.getChildren().add(enableBtn);
            }
            Button uninstallBtn = new Button("Uninstall");
            uninstallBtn.getStyleClass().add("secondary-button");
            uninstallBtn.setGraphic(new FontIcon(Codicons.TRASH));
            uninstallBtn.setOnAction(e -> actionHandler.onUninstall(installed));
            actionButtons.getChildren().add(uninstallBtn);
        }

        Button copyIdBtn = new Button("Copy ID");
        copyIdBtn.getStyleClass().add("secondary-button");
        copyIdBtn.setGraphic(new FontIcon(Codicons.FILES));
        copyIdBtn.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(sum.id().canonicalId());
            Clipboard.getSystemClipboard().setContent(cc);
            notificationService.notify(NotificationService.Level.INFO, "Copied extension ID: " + sum.id().canonicalId());
        });
        actionButtons.getChildren().add(copyIdBtn);

        if (selVer != null && !selVer.repositoryUrl().isBlank()) {
            Button repoBtn = new Button("Repository");
            repoBtn.getStyleClass().add("secondary-button");
            repoBtn.setGraphic(new FontIcon(Codicons.LINK_EXTERNAL));
            repoBtn.setOnAction(e -> confirmAndOpenExternalUrl(selVer.repositoryUrl(), "Repository"));
            actionButtons.getChildren().add(repoBtn);
        }
        if (selVer != null && !selVer.homepageUrl().isBlank()) {
            Button homeBtn = new Button("Homepage");
            homeBtn.getStyleClass().add("secondary-button");
            homeBtn.setGraphic(new FontIcon(Codicons.HOME));
            homeBtn.setOnAction(e -> confirmAndOpenExternalUrl(selVer.homepageUrl(), "Homepage"));
            actionButtons.getChildren().add(homeBtn);
        }

        Label verLbl = new Label("Version:");
        verLbl.getStyleClass().add("empty-state-body");
        verLbl.setMinWidth(Region.USE_PREF_SIZE);
        HBox verGroup = new HBox(6, verLbl, verCombo);
        verGroup.setAlignment(Pos.CENTER_LEFT);

        Label targetLbl = new Label("Target:");
        targetLbl.getStyleClass().add("empty-state-body");
        targetLbl.setMinWidth(Region.USE_PREF_SIZE);
        HBox targetGroup = new HBox(6, targetLbl, targetCombo);
        targetGroup.setAlignment(Pos.CENTER_LEFT);

        FlowPane pickerRow = new FlowPane(12, 6, verGroup, targetGroup);
        pickerRow.setAlignment(Pos.CENTER_LEFT);
        controlsArea.getChildren().addAll(pickerRow, actionButtons);

        // 3. Populate 6 Detail Tabs
        populateOverviewTab(sum, selVer, installed);
        populateReadmeTab(currentDetails);
        populateChangelogTab(currentDetails);
        populateVersionsTab(currentDetails, installed, hostPlatform);
        populateCompatibilityTab(effectiveCompat, selectedTarget, hostPlatform);
        populateDependenciesTab(selVer);

        getChildren().setAll(headerArea, controlsArea, progressArea, tabPane);
    }

    private void populateOverviewTab(
        MarketplaceModels.ExtensionSummary sum,
        MarketplaceModels.ExtensionVersion selVer,
        InstalledExtension installed
    ) {
        VBox box = new VBox(8);
        box.setPadding(new Insets(10, 4, 10, 4));

        Label desc = new Label(sum.description().isBlank() ? "No description provided by publisher." : sum.description());
        desc.getStyleClass().add("empty-state-body");
        desc.setWrapText(true);
        box.getChildren().add(desc);

        if (!sum.categories().isEmpty()) {
            Label catLbl = new Label("Categories: " + String.join(", ", sum.categories()));
            catLbl.getStyleClass().add("empty-state-body");
            catLbl.setWrapText(true);
            box.getChildren().add(catLbl);
        }
        if (selVer != null && !selVer.timestamp().isBlank()) {
            Label dateLbl = new Label("Published / Updated: " + selVer.timestamp());
            dateLbl.getStyleClass().add("empty-state-body");
            box.getChildren().add(dateLbl);
        }
        if (selVer != null && !selVer.engines().isEmpty()) {
            StringBuilder eng = new StringBuilder("Engine Requirements:");
            for (Map.Entry<String, String> entry : selVer.engines().entrySet()) {
                eng.append(" ").append(entry.getKey()).append("=").append(entry.getValue());
            }
            Label engLbl = new Label(eng.toString());
            engLbl.getStyleClass().add("empty-state-body");
            engLbl.setWrapText(true);
            box.getChildren().add(engLbl);
        }

        Label trustNote = new Label(
            "Security Policy: Downloaded .vsix packages pass streamed size limits (100 MB), published SHA-256 verification "
                + "(when provided by Open VSX), Zip Slip checks, and manifest inspection before any installation occurs. "
                + "Open VSX 'Namespace Verified' indicates registry publisher ownership, not third-party code execution approval."
        );
        trustNote.getStyleClass().add("empty-state-body");
        trustNote.setWrapText(true);
        box.getChildren().add(trustNote);

        if (installed != null) {
            Label localLoc = new Label("Local Install Path: " + installed.packageDirectory());
            localLoc.getStyleClass().add("ext-card-meta");
            localLoc.setWrapText(true);
            box.getChildren().add(localLoc);
        }
        overviewTab.setContent(wrapScroll(box));
    }

    private void populateReadmeTab(MarketplaceModels.ExtensionDetails details) {
        if (loadingDetails) {
            readmeTab.setContent(wrapScroll(new Label("Loading sanitized README from Open VSX...")));
            return;
        }
        String md = details != null ? details.readmeMarkdown() : "";
        String emptyMsg = details != null && details.readmeMissing()
            ? "README resource is not available for this extension version."
            : "Select an extension to view README documentation.";
        VBox rendered = MarketplaceMarkdownRenderer.render(
            md, emptyMsg, iconLoader, url -> confirmAndOpenExternalUrl(url, "README Link"));
        readmeTab.setContent(wrapScroll(rendered));
    }

    private void populateChangelogTab(MarketplaceModels.ExtensionDetails details) {
        if (loadingDetails) {
            changelogTab.setContent(wrapScroll(new Label("Loading sanitized Changelog from Open VSX...")));
            return;
        }
        String md = details != null ? details.changelogMarkdown() : "";
        String emptyMsg = details != null && details.changelogMissing()
            ? "Changelog resource is not available for this extension version."
            : "No changelog data loaded.";
        VBox rendered = MarketplaceMarkdownRenderer.render(
            md, emptyMsg, iconLoader, url -> confirmAndOpenExternalUrl(url, "Changelog Link"));
        changelogTab.setContent(wrapScroll(rendered));
    }

    private void populateVersionsTab(
        MarketplaceModels.ExtensionDetails details,
        InstalledExtension installed,
        MarketplaceTargetPlatform hostPlatform
    ) {
        VBox box = new VBox(6);
        box.setPadding(new Insets(10, 4, 10, 4));
        if (loadingDetails) {
            box.getChildren().add(new Label("Loading published version history..."));
            versionsTab.setContent(wrapScroll(box));
            return;
        }
        List<MarketplaceModels.ExtensionVersion> versions = details != null ? details.versions() : List.of();
        if (versions.isEmpty()) {
            box.getChildren().add(new Label("No additional versions published on Open VSX."));
            versionsTab.setContent(wrapScroll(box));
            return;
        }
        for (MarketplaceModels.ExtensionVersion v : versions) {
            String badgeText = "v" + v.version()
                + (v.preRelease() ? " [Pre-release]" : "")
                + (!v.targetPlatform().isUniversal() ? " (" + v.targetPlatform().id() + ")" : "");
            Label lbl = new Label(badgeText);
            lbl.getStyleClass().add("empty-state-body");
            Button actionBtn;
            boolean alreadyInstalledVer = installed != null && installed.installedVersions().contains(v.version());
            if (alreadyInstalledVer && installed.activeVersion().equals(v.version())) {
                actionBtn = new Button("Active");
                actionBtn.setDisable(true);
            } else if (alreadyInstalledVer) {
                actionBtn = new Button("Switch");
                actionBtn.setOnAction(e -> actionHandler.onSwitchInstalledVersion(installed, v.version()));
            } else {
                boolean compat = v.targetPlatform().isCompatibleWithHost(hostPlatform);
                actionBtn = new Button(compat ? "Install" : "Incompatible");
                actionBtn.setDisable(!compat);
                actionBtn.setOnAction(e -> actionHandler.onInstallOrUpdate(details.summary(), v.version(), v.targetPlatform()));
            }
            actionBtn.getStyleClass().add("secondary-button");
            HBox row = new HBox(10, lbl, actionBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(row);
        }
        versionsTab.setContent(wrapScroll(box));
    }

    private void populateCompatibilityTab(
        MarketplaceModels.CompatibilityAssessment compat,
        MarketplaceTargetPlatform selectedTarget,
        MarketplaceTargetPlatform hostPlatform
    ) {
        VBox box = new VBox(8);
        box.setPadding(new Insets(10, 4, 10, 4));
        Label status = new Label("Classification: " + compat.level().displayLabel()
            + (compat.provisional() ? " (Provisional — pending VSIX inspection)" : " (Verified from VSIX)"));
        status.getStyleClass().add("section-heading");
        status.setWrapText(true);

        Label targetInfo = new Label("Selected Target Platform: " + selectedTarget.displayName()
            + "  |  Current Host: " + hostPlatform.displayName()
            + (selectedTarget.isCompatibleWithHost(hostPlatform) ? " (Compatible)" : " (INCOMPATIBLE)"));
        targetInfo.getStyleClass().add("empty-state-body");
        targetInfo.setWrapText(true);

        Label summary = new Label(compat.summary());
        summary.getStyleClass().add("empty-state-body");
        summary.setWrapText(true);
        box.getChildren().addAll(status, targetInfo, summary);

        if (!compat.supportedContributions().isEmpty()) {
            Label h = new Label("Supported Declarative Resources in RKCC Studio:");
            h.getStyleClass().add("ext-badge-import");
            box.getChildren().add(h);
            for (String item : compat.supportedContributions()) {
                Label l = new Label("  ✓ " + item);
                l.getStyleClass().add("empty-state-body");
                l.setWrapText(true);
                box.getChildren().add(l);
            }
        }
        if (!compat.unsupportedContributions().isEmpty()) {
            Label h = new Label("Unsupported / Host-Required Contributions:");
            h.getStyleClass().add("ext-badge-host");
            box.getChildren().add(h);
            for (String item : compat.unsupportedContributions()) {
                Label l = new Label("  • " + item);
                l.getStyleClass().add("empty-state-body");
                l.setWrapText(true);
                box.getChildren().add(l);
            }
        }
        compatibilityTab.setContent(wrapScroll(box));
    }

    private void populateDependenciesTab(MarketplaceModels.ExtensionVersion selVer) {
        VBox box = new VBox(8);
        box.setPadding(new Insets(10, 4, 10, 4));
        if (selVer == null) {
            box.getChildren().add(new Label("Dependency metadata loading..."));
            dependenciesTab.setContent(wrapScroll(box));
            return;
        }
        if (selVer.dependencies().isEmpty() && selVer.bundledExtensions().isEmpty()) {
            Label none = new Label("No extension dependencies or bundled extension pack entries declared.");
            none.getStyleClass().add("empty-state-body");
            box.getChildren().add(none);
            dependenciesTab.setContent(wrapScroll(box));
            return;
        }
        if (!selVer.dependencies().isEmpty()) {
            Label h = new Label("Required Extension Dependencies (" + selVer.dependencies().size() + "):");
            h.getStyleClass().add("section-heading");
            box.getChildren().add(h);
            for (String dep : selVer.dependencies()) {
                Label l = new Label("  • " + dep);
                l.getStyleClass().add("empty-state-body");
                box.getChildren().add(l);
            }
        }
        if (!selVer.bundledExtensions().isEmpty()) {
            Label h = new Label("Extension Pack / Bundled Members (" + selVer.bundledExtensions().size() + "):");
            h.getStyleClass().add("section-heading");
            box.getChildren().add(h);
            for (String pack : selVer.bundledExtensions()) {
                Label l = new Label("  • " + pack);
                l.getStyleClass().add("empty-state-body");
                box.getChildren().add(l);
            }
        }
        Label note = new Label("Missing dependencies are analyzed and shown for explicit user confirmation prior to installation.");
        note.getStyleClass().add("empty-state-body");
        note.setWrapText(true);
        box.getChildren().add(note);
        dependenciesTab.setContent(wrapScroll(box));
    }

    private void confirmAndOpenExternalUrl(String rawUrl, String label) {
        String safeUrl = MarketplaceMarkdownRenderer.sanitizeLinkUrl(rawUrl);
        if (safeUrl.isEmpty()) {
            notificationService.notify(NotificationService.Level.WARNING,
                "Blocked unsafe or malformed external URL.");
            return;
        }
        Alert confirm = new Alert(
            Alert.AlertType.CONFIRMATION,
            "Open external " + label + " in your default browser?\n\n" + safeUrl,
            ButtonType.YES,
            ButtonType.CANCEL
        );
        if (getScene() != null) {
            confirm.initOwner(getScene().getWindow());
        }
        confirm.setTitle("External Link Confirmation");
        confirm.setHeaderText("Confirm Opening External URL");
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.YES) {
            return;
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI.create(safeUrl));
            }
        } catch (Exception ex) {
            notificationService.notify(NotificationService.Level.WARNING,
                "Unable to open external link: " + ex.getMessage());
        }
    }

    private static ScrollPane wrapScroll(javafx.scene.Node content) {
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("welcome-scroll");
        return sp;
    }

    private static String badgeForCompat(MarketplaceModels.CompatibilityLevel lvl) {
        return switch (lvl) {
            case SUPPORTED_DECLARATIVE -> "ext-badge-import";
            case PARTIALLY_SUPPORTED -> "ext-badge-manifest";
            case REQUIRES_JS_HOST, REQUIRES_LANGUAGE_SERVER, REQUIRES_DEBUGGER -> "ext-badge-host";
            case PLATFORM_INCOMPATIBLE, UNSUPPORTED -> "ext-badge-invalid";
            case COMPATIBILITY_UNKNOWN -> "ext-badge-neutral";
        };
    }
}
