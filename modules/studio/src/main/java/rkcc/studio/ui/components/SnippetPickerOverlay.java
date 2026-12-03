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
import rkcc.studio.language.CodeSnippet;
import rkcc.studio.language.SnippetRegistry;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Searchable language-aware snippet suggestion popup (Ctrl+Space).
 */
public final class SnippetPickerOverlay extends StackPane {

    private final SnippetRegistry snippetRegistry;
    private final Supplier<String> activeLanguageIdSupplier;
    private final Consumer<CodeSnippet> onInsertSnippet;
    private final Runnable onClosed;

    private final TextField queryField = new TextField();
    private final Label statusLabel = new Label();
    private final ListView<CodeSnippet> listView = new ListView<>();
    private String currentLanguageId = "plaintext";

    public SnippetPickerOverlay(
        SnippetRegistry snippetRegistry,
        Supplier<String> activeLanguageIdSupplier,
        Consumer<CodeSnippet> onInsertSnippet,
        Runnable onClosed
    ) {
        this.snippetRegistry = Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");
        this.activeLanguageIdSupplier = Objects.requireNonNull(activeLanguageIdSupplier, "activeLanguageIdSupplier must not be null");
        this.onInsertSnippet = Objects.requireNonNull(onInsertSnippet, "onInsertSnippet must not be null");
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

        queryField.setPromptText("Insert snippet by prefix or title...");
        queryField.getStyleClass().add("command-palette-input");
        statusLabel.getStyleClass().add("find-match-label");
        listView.getStyleClass().add("command-palette-list");
        listView.setPrefHeight(310);
        listView.setCellFactory(lv -> new SnippetCell());

        VBox card = new VBox(8, queryField, statusLabel, listView);
        card.getStyleClass().add("command-palette-box");
        card.setMaxWidth(580);
        card.setMaxHeight(410);
        getChildren().add(card);

        queryField.textProperty().addListener((o, a, query) -> refreshResults(query));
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
        currentLanguageId = activeLanguageIdSupplier.get();
        queryField.clear();
        refreshResults("");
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

    private void refreshResults(String query) {
        List<CodeSnippet> matches = snippetRegistry.searchSnippets(currentLanguageId, query);
        listView.setItems(FXCollections.observableArrayList(matches));
        statusLabel.setText(matches.isEmpty()
            ? "No built-in snippets registered for '" + currentLanguageId + "'."
            : matches.size() + " snippet(s) for " + currentLanguageId);
        if (!matches.isEmpty()) {
            listView.getSelectionModel().select(0);
        }
    }

    private void commitSelected() {
        CodeSnippet chosen = listView.getSelectionModel().getSelectedItem();
        if (chosen == null) {
            return;
        }
        hideOverlay();
        onInsertSnippet.accept(chosen);
    }

    private static final class SnippetCell extends ListCell<CodeSnippet> {
        @Override
        protected void updateItem(CodeSnippet item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label prefix = new Label(item.prefix());
            prefix.getStyleClass().add("shortcut-badge");
            Label title = new Label(item.title());
            title.getStyleClass().add("palette-item-title");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label desc = new Label(item.description());
            desc.getStyleClass().add("palette-item-category");
            HBox row = new HBox(8, prefix, title, spacer, desc);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
        }
    }
}
