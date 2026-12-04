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
import rkcc.studio.extensions.ExtensionDescriptor;
import rkcc.studio.extensions.ExtensionManifest;
import rkcc.studio.extensions.ExtensionStatus;
import rkcc.studio.extensions.InstalledExtension;
import rkcc.studio.extensions.InstalledExtensionStatus;

import java.nio.file.Files;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Virtualized Midnight Violet extension card cell displaying real discovery/installation state,
 * search highlights, compatibility & activation pills, declarative resource counts, and valid
 * state-specific quick lifecycle actions.
 */
public final class ExtensionCardListCell extends ListCell<ExtensionDescriptor> {

    public interface CardActionHandler {
        void onInstallOrImport(ExtensionDescriptor descriptor);

        void onEnable(InstalledExtension extension);

        void onDisable(InstalledExtension extension);

        void onUninstall(InstalledExtension extension);
    }

    private final Supplier<String> querySupplier;
    private final Function<String, Optional<InstalledExtension>> installedLookup;
    private final CardActionHandler actionHandler;

    public ExtensionCardListCell(Supplier<String> querySupplier) {
        this(querySupplier, id -> Optional.empty(), null);
    }

    public ExtensionCardListCell(
        Supplier<String> querySupplier,
        Function<String, Optional<InstalledExtension>> installedLookup,
        CardActionHandler actionHandler
    ) {
        this.querySupplier = querySupplier;
        this.installedLookup = installedLookup != null ? installedLookup : id -> Optional.empty();
        this.actionHandler = actionHandler;
    }

    @Override
    protected void updateItem(ExtensionDescriptor item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            setText(null);
            return;
        }

        ExtensionManifest manifest = item.manifest();
        String query = querySupplier != null ? querySupplier.get() : "";
        Optional<InstalledExtension> installedOpt = installedLookup.apply(item.extensionId());

        StackPane iconBadge = new StackPane(iconForExtension(item));
        iconBadge.getStyleClass().add("ext-card-icon-badge");

        TextFlow titleFlow = buildHighlightedText(manifest.displayName(), query);
        titleFlow.setMaxWidth(Double.MAX_VALUE);

        String displayVer = installedOpt.map(InstalledExtension::activeVersion).orElse(manifest.version());
        Label versionBadge = new Label("v" + displayVer);
        versionBadge.getStyleClass().add("ext-pill");

        HBox titleRow = new HBox(8, titleFlow, versionBadge);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(titleFlow, Priority.ALWAYS);

        Label idPublisherLabel = new Label(manifest.extensionId() + "  ·  " + manifest.publisher());
        idPublisherLabel.getStyleClass().add("ext-card-meta");

        VBox headerText = new VBox(2, titleRow, idPublisherLabel);
        HBox.setHgrow(headerText, Priority.ALWAYS);

        HBox topRow = new HBox(10, iconBadge, headerText);
        topRow.setAlignment(Pos.CENTER_LEFT);

        String descText = manifest.description().isBlank()
            ? item.compatibility().explanation()
            : manifest.description();
        Label descLabel = new Label(descText);
        descLabel.getStyleClass().add("ext-card-desc");
        descLabel.setWrapText(true);
        descLabel.setMaxHeight(36);

        FlowPane badges = new FlowPane(5, 4);

        if (installedOpt.isPresent()) {
            InstalledExtension inst = installedOpt.get();
            Label lifeBadge = new Label(inst.lifecycleState().displayLabel());
            lifeBadge.getStyleClass().addAll("ext-pill", styleClassForLifecycle(inst.lifecycleState()));
            badges.getChildren().add(lifeBadge);

            Label actBadge = new Label(inst.activationStatus().displayLabel());
            actBadge.getStyleClass().addAll("ext-pill", styleClassForActivation(inst.activationStatus()));
            badges.getChildren().add(actBadge);

            int declCount = inst.resourceCounts().totalDeclarative();
            if (declCount > 0) {
                Label declBadge = new Label(declCount + " resource" + (declCount == 1 ? "" : "s"));
                declBadge.getStyleClass().addAll("ext-pill", "ext-badge-manifest");
                badges.getChildren().add(declBadge);
            }
        } else {
            Label compatBadge = new Label(item.compatibility().primaryCategory().displayLabel());
            compatBadge.getStyleClass().addAll("ext-pill", styleClassForState(item.compatibility().state()));
            badges.getChildren().add(compatBadge);

            Label sourcePill = new Label(item.installationSource().displayLabel());
            sourcePill.getStyleClass().add("ext-pill");
            badges.getChildren().add(sourcePill);
        }

        if (!manifest.categories().isEmpty()) {
            Label catPill = new Label(manifest.categories().get(0));
            catPill.getStyleClass().add("ext-pill");
            badges.getChildren().add(catPill);
        }

        if (item.duplicateVersion()) {
            Label dupPill = new Label(item.duplicateVersions().size() + " versions");
            dupPill.getStyleClass().addAll("ext-pill", "ext-badge-host");
            badges.getChildren().add(dupPill);
        }

        VBox card = new VBox(7, topRow, descLabel, badges);

        if (actionHandler != null) {
            HBox quickRow = buildQuickActionsRow(item, installedOpt.orElse(null));
            if (!quickRow.getChildren().isEmpty()) {
                card.getChildren().add(quickRow);
            }
        }

        card.getStyleClass().add("ext-card");
        card.setMinWidth(0);
        if (getListView() != null) {
            card.maxWidthProperty().bind(getListView().widthProperty().subtract(34));
            card.prefWidthProperty().bind(getListView().widthProperty().subtract(34));
        }
        setPrefWidth(0);
        setText(null);
        setGraphic(card);
    }

    private HBox buildQuickActionsRow(ExtensionDescriptor item, InstalledExtension installed) {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_RIGHT);

        if (installed == null) {
            if (item.localPath() != null && Files.exists(item.localPath())) {
                String label = Files.isRegularFile(item.localPath()) ? "Install VSIX" : "Import";
                Button btn = compactButton(label, "primary-button", e -> actionHandler.onInstallOrImport(item));
                row.getChildren().add(btn);
            }
        } else {
            if (installed.enabled()) {
                row.getChildren().add(
                    compactButton("Disable", "secondary-button", e -> actionHandler.onDisable(installed)));
            } else {
                row.getChildren().add(
                    compactButton("Enable", "primary-button", e -> actionHandler.onEnable(installed)));
            }
            row.getChildren().add(
                compactButton("Uninstall", "secondary-button", e -> actionHandler.onUninstall(installed)));
        }
        return row;
    }

    private static Button compactButton(
        String label,
        String styleClass,
        javafx.event.EventHandler<javafx.event.ActionEvent> handler
    ) {
        Button btn = new Button(label);
        btn.getStyleClass().add(styleClass);
        btn.setStyle("-fx-font-size: 11px; -fx-padding: 3 9 3 9;");
        btn.setFocusTraversable(false);
        btn.setOnAction(e -> {
            e.consume();
            handler.handle(e);
        });
        return btn;
    }

    public static String styleClassForState(ExtensionStatus.CompatibilityState state) {
        return switch (state) {
            case IMPORT_CANDIDATE -> "ext-badge-import";
            case REQUIRES_HOST -> "ext-badge-host";
            case INVALID, UNSUPPORTED -> "ext-badge-invalid";
            case MANIFEST_VALID, DISCOVERED -> "ext-badge-manifest";
            case UNKNOWN -> "ext-badge-neutral";
        };
    }

    public static String styleClassForLifecycle(InstalledExtensionStatus.LifecycleState state) {
        return switch (state) {
            case ENABLED, INSTALLED -> "ext-badge-import";
            case PARTIALLY_ACTIVE, REQUIRES_HOST -> "ext-badge-host";
            case DISABLED -> "ext-badge-neutral";
            case FAILED, UNSUPPORTED -> "ext-badge-invalid";
            default -> "ext-badge-manifest";
        };
    }

    public static String styleClassForActivation(InstalledExtensionStatus.ContributionActivationStatus status) {
        return switch (status) {
            case ACTIVE -> "ext-badge-import";
            case PARTIALLY_ACTIVE, HOST_REQUIRED -> "ext-badge-host";
            case DISABLED, NONE -> "ext-badge-neutral";
            case FAILED, UNSUPPORTED -> "ext-badge-invalid";
        };
    }

    public static FontIcon iconForExtension(ExtensionDescriptor item) {
        Codicons icon = switch (item.compatibility().primaryCategory()) {
            case THEME_CANDIDATE -> Codicons.SYMBOL_COLOR;
            case ICON_THEME_CANDIDATE -> Codicons.FILE_MEDIA;
            case SNIPPET_CANDIDATE -> Codicons.SYMBOL_SNIPPET;
            case LANGUAGE_CONFIG_CANDIDATE, SYNTAX_GRAMMAR_CANDIDATE, REQUIRES_LANGUAGE_SERVER -> Codicons.CODE;
            case REQUIRES_DEBUG_ADAPTER -> Codicons.DEBUG_ALT;
            case REQUIRES_NATIVE_DEPENDENCY -> Codicons.PACKAGE;
            case INVALID -> Codicons.WARNING;
            default -> Codicons.EXTENSIONS;
        };
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.getStyleClass().add("action-row-icon");
        return fontIcon;
    }

    private static TextFlow buildHighlightedText(String fullText, String query) {
        String text = fullText == null ? "" : fullText;
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        TextFlow flow = new TextFlow();
        if (needle.isEmpty()) {
            Text t = new Text(text);
            t.getStyleClass().add("ext-card-title");
            flow.getChildren().add(t);
            return flow;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        int idx = lower.indexOf(needle);
        if (idx < 0) {
            Text t = new Text(text);
            t.getStyleClass().add("ext-card-title");
            flow.getChildren().add(t);
            return flow;
        }
        if (idx > 0) {
            Text pre = new Text(text.substring(0, idx));
            pre.getStyleClass().add("ext-card-title");
            flow.getChildren().add(pre);
        }
        Text match = new Text(text.substring(idx, Math.min(text.length(), idx + needle.length())));
        match.getStyleClass().add("ext-card-highlight");
        flow.getChildren().add(match);
        int tail = idx + needle.length();
        if (tail < text.length()) {
            Text post = new Text(text.substring(tail));
            post.getStyleClass().add("ext-card-title");
            flow.getChildren().add(post);
        }
        return flow;
    }
}
