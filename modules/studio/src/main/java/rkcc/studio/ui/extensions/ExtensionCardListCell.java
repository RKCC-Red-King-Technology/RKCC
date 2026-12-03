package rkcc.studio.ui.extensions;

import javafx.geometry.Pos;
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

import java.util.Locale;
import java.util.function.Supplier;

/**
 * Virtualized Midnight Violet extension card cell rendering real metadata, search highlights,
 * fallback category icons, and honest compatibility badges without fake marketplace metrics.
 */
public final class ExtensionCardListCell extends ListCell<ExtensionDescriptor> {

    private final Supplier<String> querySupplier;

    public ExtensionCardListCell(Supplier<String> querySupplier) {
        this.querySupplier = querySupplier;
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

        StackPane iconBadge = new StackPane(iconForExtension(item));
        iconBadge.getStyleClass().add("ext-card-icon-badge");

        TextFlow titleFlow = buildHighlightedText(manifest.displayName(), query);
        titleFlow.setMaxWidth(Double.MAX_VALUE);

        Label versionBadge = new Label("v" + manifest.version());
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
        Label compatBadge = new Label(item.compatibility().primaryCategory().displayLabel());
        compatBadge.getStyleClass().addAll("ext-pill", styleClassForState(item.compatibility().state()));
        badges.getChildren().add(compatBadge);

        Label sourcePill = new Label(item.installationSource().displayLabel());
        sourcePill.getStyleClass().add("ext-pill");
        badges.getChildren().add(sourcePill);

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

    public static String styleClassForState(ExtensionStatus.CompatibilityState state) {
        return switch (state) {
            case IMPORT_CANDIDATE -> "ext-badge-import";
            case REQUIRES_HOST -> "ext-badge-host";
            case INVALID, UNSUPPORTED -> "ext-badge-invalid";
            case MANIFEST_VALID, DISCOVERED -> "ext-badge-manifest";
            case UNKNOWN -> "ext-badge-neutral";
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
