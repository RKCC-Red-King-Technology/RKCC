package rkcc.studio.ui.components;

import rkcc.studio.language.StructureNavigator;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Searchable symbol navigation popup (Ctrl+Shift+O).
 */
public final class SymbolPickerOverlay extends StackPane {

    private final Consumer<StructureNavigator.Symbol> onSelect;
    private final Runnable onClosed;

    private final TextField queryField = new TextField();
    private final Label statusLabel = new Label();
    private final ListView<StructureNavigator.Symbol> listView = new ListView<>();
    private List<StructureNavigator.Symbol> allSymbols = List.of();

    public SymbolPickerOverlay(
        Consumer<StructureNavigator.Symbol> onSelect,
        Runnable onClosed
    ) {
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect must not be null");
        this.onClosed = onClosed;

        getStyleClass().add("command-palette-backdrop");
        setVisible(false);
        setManaged(false);
        setAlignment(Pos.TOP_CENTER);
        setPadding(new Insets(58, 24, 24, 24));

        setOnMouseClicked(e -> {
            if (e.getTarget() == this) {
                hideOverlay();
            }
        });

        queryField.setPromptText("Go to Symbol (type to filter)...");
        queryField.getStyleClass().add("command-palette-input");
        statusLabel.getStyleClass().add("find-match-label");
        listView.getStyleClass().add("command-palette-list");
        listView.setPrefHeight(310);
        listView.setCellFactory(lv -> new SymbolCell());

        VBox card = new VBox(8, queryField, statusLabel, listView);
        card.getStyleClass().add("command-palette-box");
        card.setMaxWidth(580);
        card.setMaxHeight(410);
        getChildren().add(card);

        queryField.textProperty().addListener((o, a, query) -> refresh(query));
        queryField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                hideOverlay();
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN && !listView.getItems().isEmpty()) {
                int next = Math.min(listView.getItems().size() - 1, listView.getSelectionModel().getSelectedIndex() + 1);
                listView.getSelectionModel().select(next);
                listView.scrollTo(next);
                e.consume();
            } else if (e.getCode() == KeyCode.UP && !listView.getItems().isEmpty()) {
                int prev = Math.max(0, listView.getSelectionModel().getSelectedIndex() - 1);
                listView.getSelectionModel().select(prev);
                listView.scrollTo(prev);
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                commitSelected();
                e.consume();
            }
        });

        listView.setOnMouseClicked(e -> {
            if (e.getClickCount() >= 1) {
                commitSelected();
            }
        });
    }

    public void openOverlay(List<StructureNavigator.Symbol> symbols) {
        this.allSymbols = symbols == null ? List.of() : symbols;
        queryField.clear();
        refresh("");
        setVisible(true);
        setManaged(true);
        Platform.runLater(queryField::requestFocus);
    }

    public void hideOverlay() {
        setVisible(false);
        setManaged(false);
        if (onClosed != null) {
            onClosed.run();
        }
    }

    private void refresh(String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<StructureNavigator.Symbol> matches = allSymbols.stream()
            .filter(s -> needle.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(needle))
            .toList();
        listView.setItems(FXCollections.observableArrayList(matches));
        statusLabel.setText(matches.isEmpty()
            ? "No matching symbols"
            : matches.size() + " symbol(s)");
        if (!matches.isEmpty()) {
            listView.getSelectionModel().select(0);
        }
    }

    private void commitSelected() {
        StructureNavigator.Symbol chosen = listView.getSelectionModel().getSelectedItem();
        if (chosen == null) {
            return;
        }
        hideOverlay();
        onSelect.accept(chosen);
    }

    private static final class SymbolCell extends ListCell<StructureNavigator.Symbol> {
        @Override
        protected void updateItem(StructureNavigator.Symbol item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }

            Label badge = new Label(badgeText(item.kind()));
            badge.getStyleClass().addAll(
                "symbol-kind-badge",
                "symbol-kind-" + item.kind().name().toLowerCase(Locale.ROOT)
            );

            Label name = new Label(item.name());
            name.getStyleClass().add("symbol-name");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            String kindLabel = item.kind().name().charAt(0)
                + item.kind().name().substring(1).toLowerCase(Locale.ROOT);
            Label meta = new Label(kindLabel + " · Line " + item.lineNumber());
            meta.getStyleClass().add("palette-item-category");

            HBox row = new HBox(8, badge, name, spacer, meta);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(0, 0, 0, Math.min(item.depth(), 4) * 8));
            setGraphic(row);
        }

        private static String badgeText(StructureNavigator.SymbolKind k) {
            return switch (k) {
                case CLASS -> "C";
                case METHOD -> "M";
                case FUNCTION -> "ƒ";
                case HEADING -> "#";
            };
        }
    }
}