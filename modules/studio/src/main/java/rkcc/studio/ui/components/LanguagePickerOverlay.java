package rkcc.studio.ui.components;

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
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Searchable Midnight Violet Language Mode selector popup accessible via Status Bar or Command Palette.
 */
public final class LanguagePickerOverlay extends StackPane {

    private record LanguageChoice(String id, String title, String detail, boolean autoDetect) {
    }

    private final LanguageRegistry registry;
    private final Supplier<LanguageDefinition> detectedLanguageSupplier;
    private final Consumer<String> onSelectLanguageId;
    private final Runnable onClosed;

    private final TextField queryField = new TextField();
    private final ListView<LanguageChoice> listView = new ListView<>();

    public LanguagePickerOverlay(
        LanguageRegistry registry,
        Supplier<LanguageDefinition> detectedLanguageSupplier,
        Consumer<String> onSelectLanguageId,
        Runnable onClosed
    ) {
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.detectedLanguageSupplier = Objects.requireNonNull(detectedLanguageSupplier, "detectedLanguageSupplier must not be null");
        this.onSelectLanguageId = Objects.requireNonNull(onSelectLanguageId, "onSelectLanguageId must not be null");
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

        queryField.setPromptText("Select Language Mode (type to filter)...");
        queryField.getStyleClass().add("command-palette-input");
        listView.getStyleClass().add("command-palette-list");
        listView.setPrefHeight(330);
        listView.setCellFactory(lv -> new ChoiceCell());

        VBox card = new VBox(8, queryField, listView);
        card.getStyleClass().add("command-palette-box");
        card.setMaxWidth(520);
        card.setMaxHeight(410);
        getChildren().add(card);

        queryField.textProperty().addListener((o, a, query) -> refreshChoices(query));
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

    public void openOverlay() {
        queryField.clear();
        refreshChoices("");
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

    private void refreshChoices(String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        LanguageDefinition detected = detectedLanguageSupplier.get();
        List<LanguageChoice> items = new ArrayList<>();
        if (needle.isEmpty() || "auto detect".contains(needle)) {
            items.add(new LanguageChoice(
                null,
                "Auto Detect (" + (detected != null ? detected.displayName() : "Plain Text") + ")",
                "clear override",
                true
            ));
        }
        for (LanguageDefinition def : registry.allLanguages()) {
            if (needle.isEmpty()
                || def.displayName().toLowerCase(Locale.ROOT).contains(needle)
                || def.id().toLowerCase(Locale.ROOT).contains(needle)) {
                items.add(new LanguageChoice(def.id(), def.displayName(), def.id(), false));
            }
        }
        listView.setItems(FXCollections.observableArrayList(items));
        if (!items.isEmpty()) {
            listView.getSelectionModel().select(0);
        }
    }

    private void commitSelected() {
        LanguageChoice chosen = listView.getSelectionModel().getSelectedItem();
        if (chosen == null) {
            return;
        }
        hideOverlay();
        onSelectLanguageId.accept(chosen.id());
    }

    private static final class ChoiceCell extends ListCell<LanguageChoice> {
        @Override
        protected void updateItem(LanguageChoice item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label title = new Label(item.title());
            title.getStyleClass().add("palette-item-title");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label idLabel = new Label(item.detail());
            idLabel.getStyleClass().add("palette-item-category");
            HBox row = new HBox(8, title, spacer, idLabel);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
        }
    }
}
