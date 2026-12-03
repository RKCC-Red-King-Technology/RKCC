package rkcc.studio.ui.components;

import javafx.application.Platform;
import javafx.collections.FXCollections;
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
import rkcc.studio.search.QuickFileSearchService;
import rkcc.studio.workspace.WorkspaceModel;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Floating Quick File Search overlay (Ctrl+P) indexing workspace files asynchronously.
 */
public final class QuickFileSearchOverlay extends StackPane {

    private final QuickFileSearchService searchService;
    private final Supplier<WorkspaceModel> workspaceSupplier;
    private final BooleanSupplier includeHiddenSupplier;
    private final Consumer<Path> onOpenFile;
    private final Runnable onClosed;

    private final TextField queryField = new TextField();
    private final Label statusLabel = new Label("Type a filename to open...");
    private final ListView<QuickFileSearchService.QuickFileMatch> resultsList = new ListView<>();

    private volatile List<Path> cachedFiles = List.of();

    public QuickFileSearchOverlay(
        QuickFileSearchService searchService,
        Supplier<WorkspaceModel> workspaceSupplier,
        BooleanSupplier includeHiddenSupplier,
        Consumer<Path> onOpenFile,
        Runnable onClosed
    ) {
        this.searchService = Objects.requireNonNull(searchService, "searchService must not be null");
        this.workspaceSupplier = Objects.requireNonNull(workspaceSupplier, "workspaceSupplier must not be null");
        this.includeHiddenSupplier = Objects.requireNonNull(includeHiddenSupplier, "includeHiddenSupplier must not be null");
        this.onOpenFile = Objects.requireNonNull(onOpenFile, "onOpenFile must not be null");
        this.onClosed = onClosed;

        getStyleClass().add("command-palette-backdrop");
        setVisible(false);
        setManaged(false);
        setAlignment(Pos.TOP_CENTER);
        setPadding(new javafx.geometry.Insets(58, 24, 24, 24));

        setOnMouseClicked(e -> {
            if (e.getTarget() == this) {
                hideOverlay();
            }
        });

        queryField.setPromptText("Go to file by name or relative path...");
        queryField.getStyleClass().add("command-palette-input");
        statusLabel.getStyleClass().add("find-match-label");

        resultsList.getStyleClass().add("command-palette-list");
        resultsList.setPrefHeight(340);
        resultsList.setCellFactory(list -> new QuickFileCell());

        VBox card = new VBox(8, queryField, statusLabel, resultsList);
        card.getStyleClass().add("command-palette-box");
        card.setMaxWidth(640);
        card.setMaxHeight(430);

        getChildren().add(card);

        queryField.textProperty().addListener((obs, o, query) -> refreshResults(query));
        queryField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                hideOverlay();
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN && !resultsList.getItems().isEmpty()) {
                int next = Math.min(resultsList.getItems().size() - 1, resultsList.getSelectionModel().getSelectedIndex() + 1);
                resultsList.getSelectionModel().select(next);
                resultsList.scrollTo(next);
                e.consume();
            } else if (e.getCode() == KeyCode.UP && !resultsList.getItems().isEmpty()) {
                int prev = Math.max(0, resultsList.getSelectionModel().getSelectedIndex() - 1);
                resultsList.getSelectionModel().select(prev);
                resultsList.scrollTo(prev);
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                openSelected();
                e.consume();
            }
        });

        resultsList.setOnMouseClicked(e -> openSelected());
        resultsList.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                openSelected();
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                hideOverlay();
                e.consume();
            }
        });
    }

    public void openOverlay() {
        WorkspaceModel workspace = workspaceSupplier.get();
        queryField.clear();
        resultsList.getItems().clear();
        setVisible(true);
        setManaged(true);
        queryField.requestFocus();

        if (workspace.isEmpty()) {
            cachedFiles = List.of();
            statusLabel.setText("Open a workspace folder first to search project files.");
            return;
        }
        statusLabel.setText("Indexing workspace files...");
        boolean showHidden = includeHiddenSupplier.getAsBoolean();
        CompletableFuture
            .supplyAsync(() -> searchService.collectWorkspaceFiles(workspace, showHidden))
            .thenAccept(files -> Platform.runLater(() -> {
                cachedFiles = files;
                refreshResults(queryField.getText());
            }));
    }

    public void hideOverlay() {
        if (!isVisible()) {
            return;
        }
        setVisible(false);
        setManaged(false);
        if (onClosed != null) {
            onClosed.run();
        }
    }

    private void refreshResults(String query) {
        WorkspaceModel workspace = workspaceSupplier.get();
        if (workspace.isEmpty()) {
            resultsList.getItems().clear();
            return;
        }
        List<QuickFileSearchService.QuickFileMatch> matches =
            searchService.search(workspace, cachedFiles, query, 80);
        resultsList.setItems(FXCollections.observableArrayList(matches));
        if (matches.isEmpty()) {
            statusLabel.setText("No matching files in workspace");
        } else {
            statusLabel.setText(matches.size() + " matching file(s)");
            resultsList.getSelectionModel().selectFirst();
        }
    }

    private void openSelected() {
        QuickFileSearchService.QuickFileMatch selected = resultsList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        hideOverlay();
        onOpenFile.accept(selected.file());
    }

    private static final class QuickFileCell extends ListCell<QuickFileSearchService.QuickFileMatch> {
        @Override
        protected void updateItem(QuickFileSearchService.QuickFileMatch item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label nameLabel = new Label(item.fileName());
            nameLabel.getStyleClass().add("command-title-label");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Label relLabel = new Label(item.relativePath());
            relLabel.getStyleClass().add("recent-entry-path");

            HBox row = new HBox(8, FileIconProvider.forFilePath(item.file()), nameLabel, spacer, relLabel);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
        }
    }
}
