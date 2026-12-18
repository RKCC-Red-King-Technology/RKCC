package rkcc.studio.ui.extensions;

import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.extensions.ExtensionInstallationPlan;
import rkcc.studio.extensions.ExtensionStatus;
import rkcc.studio.marketplace.MarketplaceModels;
import rkcc.studio.marketplace.MarketplaceService;

import java.util.List;
import java.util.Objects;

/**
 * Midnight Violet pre-installation confirmation dialog presenting honest compatibility analysis,
 * supported vs. unsupported contributions, dependencies, security warnings, and destination info.
 */
public final class ExtensionInstallationPreviewDialog {

    public record MarketplaceConfirmationChoice(boolean confirmed, boolean installDependencies) {
    }

    private ExtensionInstallationPreviewDialog() {
    }

    public static MarketplaceConfirmationChoice showAndConfirmMarketplace(
        MarketplaceService.PreparedInstall prepared,
        Window owner
    ) {
        Objects.requireNonNull(prepared, "prepared must not be null");
        ExtensionInstallationPlan plan = prepared.installationPlan();
        Dialog<ButtonType> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(plan.operationKind().displayLabel() + " (Open VSX) — " + StudioMetadata.APP_NAME);

        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("studio-dialog");
        if (owner != null && owner.getScene() != null && !owner.getScene().getStylesheets().isEmpty()) {
            pane.getStylesheets().addAll(owner.getScene().getStylesheets());
        }

        String installActionLabel = switch (plan.operationKind()) {
            case UPGRADE -> "Update to v" + plan.manifest().version();
            case DOWNGRADE -> "Downgrade to v" + plan.manifest().version();
            case REINSTALL -> "Reinstall v" + plan.manifest().version();
            default -> "Install into RKCC Studio";
        };
        ButtonType confirmType = new ButtonType(installActionLabel, ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(confirmType, cancelType);

        VBox content = new VBox(10);
        content.setPadding(new Insets(12));
        content.setPrefWidth(590);

        Label headerTitle = new Label(plan.manifest().displayName() + "  v" + plan.manifest().version());
        headerTitle.getStyleClass().add("welcome-heading");

        var dl = prepared.downloadResult();
        String checksumInfo = dl.checksumVerified()
            ? "Verified against registry SHA-256 (" + dl.localSha256Hex().substring(0, 12) + "...)"
            : "Local SHA-256 computed (" + dl.localSha256Hex().substring(0, 12) + "...; registry did not publish checksum)";

        Label meta = new Label(
            "ID: " + plan.manifest().extensionId()
                + "  ·  Publisher: " + plan.manifest().publisher()
                + "\nTarget Platform: " + prepared.versionMeta().targetPlatform().displayName()
                + "  ·  Size: " + formatBytes(dl.bytesDownloaded())
                + "\nIntegrity: " + checksumInfo
                + "\nInspected Compatibility: " + prepared.compatibility().level().displayLabel()
                + "\nDestination: " + plan.destinationVersionDirectory()
        );
        meta.getStyleClass().add("recent-entry-path");
        meta.setWrapText(true);

        StringBuilder body = new StringBuilder();
        body.append(prepared.compatibility().summary()).append("\n\n");
        body.append("Supported Declarative Contributions:\n");
        if (prepared.compatibility().supportedContributions().isEmpty()) {
            body.append("  • None\n");
        } else {
            for (String s : prepared.compatibility().supportedContributions()) {
                body.append("  • ").append(s).append('\n');
            }
        }
        body.append("\nUnsupported / Host-Bound Contributions:\n");
        if (prepared.compatibility().unsupportedContributions().isEmpty()) {
            body.append("  • None\n");
        } else {
            for (String u : prepared.compatibility().unsupportedContributions()) {
                body.append("  • ").append(u).append('\n');
            }
        }

        List<MarketplaceModels.DependencyPlanNode> deps = prepared.dependencyNodes();
        long missingInstallableCount = deps.stream()
            .filter(d -> !d.alreadyInstalled() && !d.cycleDetected()
                && d.compatibility() != MarketplaceModels.CompatibilityLevel.PLATFORM_INCOMPATIBLE)
            .count();
        if (!deps.isEmpty()) {
            body.append("\nDependency & Extension Pack Plan:\n");
            for (var dep : deps) {
                body.append("  • ").append(dep.extensionId())
                    .append(dep.extensionPackItem() ? " [Pack]" : " [Dep]")
                    .append(dep.alreadyInstalled() ? " — Installed" : (" — v" + dep.resolvedVersion() + " · " + dep.statusNote()))
                    .append('\n');
            }
        }

        Label detailsLabel = new Label(body.toString().trim());
        detailsLabel.getStyleClass().add("empty-state-body");
        detailsLabel.setWrapText(true);

        ScrollPane scroll = new ScrollPane(detailsLabel);
        scroll.getStyleClass().add("welcome-scroll");
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(280);

        CheckBox depsBox = new CheckBox(
            "Also download & install " + missingInstallableCount + " missing compatible dependency extension(s)");
        depsBox.getStyleClass().add("studio-checkbox");
        depsBox.setSelected(false);
        depsBox.setVisible(missingInstallableCount > 0);
        depsBox.setManaged(missingInstallableCount > 0);

        content.getChildren().addAll(headerTitle, meta, scroll, depsBox);
        pane.setContent(content);

        boolean ok = dialog.showAndWait().map(bt -> bt == confirmType).orElse(false);
        return new MarketplaceConfirmationChoice(ok, ok && missingInstallableCount > 0 && depsBox.isSelected());
    }

    public static boolean showAndConfirm(ExtensionInstallationPlan plan, Window owner) {
        Objects.requireNonNull(plan, "plan must not be null");
        Dialog<ButtonType> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(plan.operationKind().displayLabel() + " — " + StudioMetadata.APP_NAME);

        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("studio-dialog");
        if (owner != null && owner.getScene() != null && !owner.getScene().getStylesheets().isEmpty()) {
            pane.getStylesheets().addAll(owner.getScene().getStylesheets());
        }

        String installActionLabel = switch (plan.operationKind()) {
            case UPGRADE -> "Upgrade to v" + plan.manifest().version();
            case DOWNGRADE -> "Downgrade to v" + plan.manifest().version();
            case REINSTALL -> "Reinstall v" + plan.manifest().version();
            case IMPORT_LOCAL_DIRECTORY -> "Import into RKCC Studio";
            case INSTALL_VSIX -> "Install";
        };
        ButtonType confirmType = new ButtonType(installActionLabel, ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(confirmType, cancelType);

        VBox content = new VBox(10);
        content.setPadding(new Insets(12));
        content.setPrefWidth(560);

        Label headerTitle = new Label(plan.manifest().displayName() + "  v" + plan.manifest().version());
        headerTitle.getStyleClass().add("welcome-heading");

        Label meta = new Label(
            "ID: " + plan.manifest().extensionId()
                + "  ·  Publisher: " + plan.manifest().publisher()
                + "\nOperation: " + plan.operationKind().displayLabel()
                + (plan.existingActiveVersion() != null
                    ? " (Current active version: v" + plan.existingActiveVersion() + ")" : "")
                + "\nSource: " + plan.installationSource().displayLabel()
                + " (" + formatBytes(plan.packageSizeBytes()) + ")"
                + "\nSource Path: " + plan.sourcePath()
                + "\nDestination: " + plan.destinationVersionDirectory()
                + "\nCompatibility Classification: " + plan.compatibility().state().displayLabel()
                + " / " + plan.compatibility().primaryCategory().displayLabel()
        );
        meta.getStyleClass().add("recent-entry-path");
        meta.setWrapText(true);

        StringBuilder body = new StringBuilder();
        body.append("Installation Mode:\n");
        if (plan.manifest().hasExecutableEntryPoint()
            || plan.compatibility().state() == ExtensionStatus.CompatibilityState.REQUIRES_HOST) {
            body.append("  • Declarative resources only. Executable JavaScript entry points and VS Code APIs will NOT run (Extension Host unavailable).\n\n");
        } else if (!plan.supportedContributionsSummary().isEmpty()) {
            body.append("  • Declarative resources only (themes, snippets, language configs); zero extension code executed.\n\n");
        } else {
            body.append("  • Manifest metadata archival only; no supported declarative contributions detected.\n\n");
        }

        body.append("Supported Contributions:\n");
        if (plan.supportedContributionsSummary().isEmpty()) {
            body.append("  • None\n");
        } else {
            for (String s : plan.supportedContributionsSummary()) {
                body.append("  • ").append(s).append('\n');
            }
        }

        body.append("\nUnsupported / Host-Bound Contributions:\n");
        if (plan.unsupportedContributionsSummary().isEmpty()) {
            body.append("  • None\n");
        } else {
            for (String u : plan.unsupportedContributionsSummary()) {
                body.append("  • ").append(u).append('\n');
            }
        }

        var dep = plan.dependencyReport();
        if (!dep.requiredDependencies().isEmpty() || dep.isExtensionPack()) {
            body.append("\nDependencies & Extension Pack:\n");
            if (!dep.requiredDependencies().isEmpty()) {
                body.append("  • Required: ").append(String.join(", ", dep.requiredDependencies())).append('\n');
            }
            if (!dep.missingDependencies().isEmpty()) {
                body.append("  • Missing (not auto-downloaded): ")
                    .append(String.join(", ", dep.missingDependencies())).append('\n');
            }
            if (dep.isExtensionPack()) {
                body.append("  • Extension Pack references (not installed automatically): ")
                    .append(String.join(", ", dep.packMembers())).append('\n');
            }
        }

        if (!plan.securityWarnings().isEmpty()) {
            body.append("\nSecurity & Compatibility Warnings:\n");
            for (String w : plan.securityWarnings()) {
                body.append("  • ").append(w).append('\n');
            }
        }

        Label detailsLabel = new Label(body.toString().trim());
        detailsLabel.getStyleClass().add("empty-state-body");
        detailsLabel.setWrapText(true);

        ScrollPane scroll = new ScrollPane(detailsLabel);
        scroll.getStyleClass().add("welcome-scroll");
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(290);

        content.getChildren().addAll(headerTitle, meta, scroll);
        pane.setContent(content);

        return dialog.showAndWait().map(bt -> bt == confirmType).orElse(false);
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
