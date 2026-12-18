package rkcc.studio.ui.extensions;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.extensions.InstalledExtension;
import rkcc.studio.extensions.SemVerComparator;
import rkcc.studio.marketplace.MarketplaceModels;
import rkcc.studio.marketplace.MarketplaceTargetPlatform;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Virtualized Midnight Violet marketplace extension card displaying live Open VSX metadata,
 * async bounded raster icon, download statistics, rating when published, compatibility badge, and
 * synchronized install/update/lifecycle controls.
 */
public final class MarketplaceCardListCell extends ListCell<MarketplaceModels.ExtensionSummary> {

    public interface CardActionHandler {
        void onInstallOrUpdate(MarketplaceModels.ExtensionSummary item);

        void onCancelInstall(MarketplaceModels.ExtensionSummary item);
    }

    private final Supplier<String> querySupplier;
    private final MarketplaceIconLoader iconLoader;
    private final Function<String, Optional<InstalledExtension>> installedLookup;
    private final Predicate<String> activeInstallLookup;
    private final CardActionHandler actionHandler;

    public MarketplaceCardListCell(
        Supplier<String> querySupplier,
        MarketplaceIconLoader iconLoader,
        Function<String, Optional<InstalledExtension>> installedLookup,
        Predicate<String> activeInstallLookup,
        CardActionHandler actionHandler
    ) {
        this.querySupplier = querySupplier;
        this.iconLoader = iconLoader;
        this.installedLookup = installedLookup != null ? installedLookup : id -> Optional.empty();
        this.activeInstallLookup = activeInstallLookup != null ? activeInstallLookup : id -> false;
        this.actionHandler = actionHandler;
    }

    @Override
    protected void updateItem(MarketplaceModels.ExtensionSummary item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            setText(null);
            return;
        }

        String canonicalId = item.id().canonicalId();
        String query = querySupplier != null ? querySupplier.get() : "";
        Optional<InstalledExtension> installedOpt = installedLookup.apply(canonicalId);
        boolean busyInstalling = activeInstallLookup.test(canonicalId);

        StackPane iconBadge = new StackPane(MarketplaceIconLoader.createFallbackIcon(26));
        iconBadge.getStyleClass().add("ext-card-icon-badge");
        iconBadge.setUserData(canonicalId + "@" + item.iconUrl());
        if (iconLoader != null && !item.iconUrl().isBlank()) {
            final String token = canonicalId + "@" + item.iconUrl();
            iconLoader.loadIconAsync(item.iconUrl(), 26, imageView -> {
                if (token.equals(iconBadge.getUserData())) {
                    iconBadge.getChildren().setAll(imageView);
                }
            });
        }

        TextFlow titleFlow = buildHighlightedText(item.displayName(), query);
        titleFlow.setMaxWidth(Double.MAX_VALUE);

        String verText = "v" + (item.version().isBlank() ? "?" : item.version());
        Label verBadge = new Label(verText);
        verBadge.getStyleClass().add("ext-pill");

        HBox titleRow = new HBox(6, titleFlow, verBadge);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(titleFlow, Priority.ALWAYS);

        String publisherMeta = item.id().canonicalId() + " · " + item.id().namespace()
            + (item.verifiedPublisher() ? " (NS Verified)" : "");
        Label metaLabel = new Label(publisherMeta);
        metaLabel.getStyleClass().add("ext-card-meta");

        VBox headerText = new VBox(2, titleRow, metaLabel);
        HBox.setHgrow(headerText, Priority.ALWAYS);

        HBox topRow = new HBox(10, iconBadge, headerText);
        topRow.setAlignment(Pos.CENTER_LEFT);

        String descText = item.description().isBlank()
            ? item.preliminaryCompatibility().summary()
            : item.description();
        Label descLabel = new Label(descText);
        descLabel.getStyleClass().add("ext-card-desc");
        descLabel.setWrapText(true);
        descLabel.setMaxHeight(34);

        FlowPane badges = new FlowPane(5, 4);

        if (item.downloadCount() > 0) {
            Label dlPill = new Label("↓ " + formatCompactCount(item.downloadCount()));
            dlPill.getStyleClass().addAll("ext-pill", "ext-badge-neutral");
            badges.getChildren().add(dlPill);
        }
        if (item.averageRating() != null) {
            String ratingTxt = String.format(Locale.US, "★ %.1f%s",
                item.averageRating(),
                item.reviewCount() != null ? " (" + item.reviewCount() + ")" : "");
            Label ratePill = new Label(ratingTxt);
            ratePill.getStyleClass().addAll("ext-pill", "ext-badge-manifest");
            badges.getChildren().add(ratePill);
        }

        if (installedOpt.isPresent()) {
            InstalledExtension inst = installedOpt.get();
            boolean hasUpdate = !item.version().isBlank()
                && SemVerComparator.INSTANCE.compare(item.version(), inst.activeVersion()) > 0;
            Label instPill = new Label(hasUpdate
                ? "Update " + inst.activeVersion() + " → " + item.version()
                : inst.lifecycleState().displayLabel() + " (" + inst.activeVersion() + ")");
            instPill.getStyleClass().addAll("ext-pill", hasUpdate ? "ext-badge-host" : "ext-badge-import");
            badges.getChildren().add(instPill);
        }

        MarketplaceModels.CompatibilityLevel compatLvl = item.preliminaryCompatibility().level();
        if (compatLvl != MarketplaceModels.CompatibilityLevel.COMPATIBILITY_UNKNOWN) {
            Label compatPill = new Label(compatLvl.displayLabel());
            compatPill.getStyleClass().addAll("ext-pill", styleClassForCompat(compatLvl));
            badges.getChildren().add(compatPill);
        } else {
            Label provisionalPill = new Label("Provisional (Inspect VSIX)");
            provisionalPill.getStyleClass().addAll("ext-pill", "ext-badge-neutral");
            badges.getChildren().add(provisionalPill);
        }

        if (item.deprecated()) {
            Label depPill = new Label("Deprecated");
            depPill.getStyleClass().addAll("ext-pill", "ext-badge-invalid");
            badges.getChildren().add(depPill);
        }

        HBox actionRow = new HBox(6);
        actionRow.setAlignment(Pos.CENTER_RIGHT);

        boolean hostCompatible = item.targetPlatform()
            .isCompatibleWithHost(MarketplaceTargetPlatform.detectHostPlatform());

        if (busyInstalling) {
            Button cancelBtn = new Button("Cancel");
            cancelBtn.getStyleClass().addAll("secondary-button", "ext-card-action");
            cancelBtn.setGraphic(new FontIcon(Codicons.DEBUG_STOP));
            if (actionHandler != null) {
                cancelBtn.setOnAction(e -> actionHandler.onCancelInstall(item));
            }
            actionRow.getChildren().add(cancelBtn);
        } else if (installedOpt.isPresent()) {
            InstalledExtension inst = installedOpt.get();
            boolean hasUpdate = !item.version().isBlank()
                && SemVerComparator.INSTANCE.compare(item.version(), inst.activeVersion()) > 0
                && hostCompatible;
            if (hasUpdate) {
                Button updateBtn = new Button("Update");
                updateBtn.getStyleClass().addAll("primary-button", "ext-card-action");
                updateBtn.setGraphic(new FontIcon(Codicons.CLOUD_DOWNLOAD));
                if (actionHandler != null) {
                    updateBtn.setOnAction(e -> actionHandler.onInstallOrUpdate(item));
                }
                actionRow.getChildren().add(updateBtn);
            } else {
                Label done = new Label("Installed");
                done.getStyleClass().addAll("ext-pill", "ext-badge-import");
                actionRow.getChildren().add(done);
            }
        } else {
            Button installBtn = new Button(hostCompatible ? "Install" : "Incompatible");
            installBtn.getStyleClass().addAll(hostCompatible ? "primary-button" : "secondary-button", "ext-card-action");
            installBtn.setGraphic(new FontIcon(hostCompatible ? Codicons.CLOUD_DOWNLOAD : Codicons.WARNING));
            installBtn.setDisable(!hostCompatible);
            if (actionHandler != null && hostCompatible) {
                installBtn.setOnAction(e -> actionHandler.onInstallOrUpdate(item));
            }
            actionRow.getChildren().add(installBtn);
        }

        VBox card = new VBox(5, topRow, descLabel, badges, actionRow);
        card.getStyleClass().add("extension-card");
        card.setMaxWidth(Double.MAX_VALUE);
        setPrefWidth(0);
        setGraphic(card);
        setText(null);
    }

    public static String formatCompactCount(long count) {
        if (count >= 1_000_000L) {
            return String.format(Locale.US, "%.1fM", count / 1_000_000.0);
        }
        if (count >= 1_000L) {
            return String.format(Locale.US, "%.1fK", count / 1_000.0);
        }
        return String.valueOf(count);
    }

    private static String styleClassForCompat(MarketplaceModels.CompatibilityLevel lvl) {
        return switch (lvl) {
            case SUPPORTED_DECLARATIVE -> "ext-badge-import";
            case PARTIALLY_SUPPORTED -> "ext-badge-manifest";
            case REQUIRES_JS_HOST, REQUIRES_LANGUAGE_SERVER, REQUIRES_DEBUGGER -> "ext-badge-host";
            case PLATFORM_INCOMPATIBLE, UNSUPPORTED -> "ext-badge-invalid";
            case COMPATIBILITY_UNKNOWN -> "ext-badge-neutral";
        };
    }

    private static TextFlow buildHighlightedText(String rawText, String rawQuery) {
        String safeText = rawText == null ? "" : rawText;
        String needle = rawQuery == null ? "" : rawQuery.trim();
        TextFlow flow = new TextFlow();
        if (needle.isEmpty()) {
            Text t = new Text(safeText);
            t.getStyleClass().add("ext-card-title");
            flow.getChildren().add(t);
            return flow;
        }
        String lowerText = safeText.toLowerCase(Locale.ROOT);
        String lowerNeedle = needle.toLowerCase(Locale.ROOT);
        int idx = 0;
        int matchAt;
        while ((matchAt = lowerText.indexOf(lowerNeedle, idx)) >= 0) {
            if (matchAt > idx) {
                Text plain = new Text(safeText.substring(idx, matchAt));
                plain.getStyleClass().add("ext-card-title");
                flow.getChildren().add(plain);
            }
            Text hit = new Text(safeText.substring(matchAt, matchAt + needle.length()));
            hit.getStyleClass().add("ext-card-title-match");
            flow.getChildren().add(hit);
            idx = matchAt + needle.length();
        }
        if (idx < safeText.length()) {
            Text tail = new Text(safeText.substring(idx));
            tail.getStyleClass().add("ext-card-title");
            flow.getChildren().add(tail);
        }
        return flow;
    }
}
