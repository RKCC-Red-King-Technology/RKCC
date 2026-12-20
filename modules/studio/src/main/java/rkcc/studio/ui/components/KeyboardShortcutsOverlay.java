package rkcc.studio.ui.components;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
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
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/** Searchable keyboard shortcuts cheat sheet. Esc or a backdrop click closes it. */
public final class KeyboardShortcutsOverlay extends StackPane {

    public record Entry(String action, String category, String keys) {
        boolean matches(String query) {
            String hay = (action + " " + category + " " + keys.replace('+', ' ')).toLowerCase(Locale.ROOT);
            for (String token : query.toLowerCase(Locale.ROOT).split("[\\s+]+")) {
                if (!token.isEmpty() && !hay.contains(token)) {
                    return false;
                }
            }
            return true;
        }
    }

    private final Supplier<List<Entry>> entriesSupplier;
    private final Runnable onClosed;
    private final TextField searchField = new TextField();
    private final ObservableList<Entry> all = FXCollections.observableArrayList();
    private final FilteredList<Entry> filtered = new FilteredList<>(all);
    private final ListView<Entry> list = new ListView<>(filtered);
    private final Label countLabel = new Label();

    public KeyboardShortcutsOverlay(Supplier<List<Entry>> entriesSupplier, Runnable onClosed) {
        this.entriesSupplier = Objects.requireNonNull(entriesSupplier);
        this.onClosed = onClosed != null ? onClosed : () -> { };

        getStyleClass().add("command-palette-backdrop");
        setVisible(false);
        setManaged(false);

        Label title = new Label("Keyboard Shortcuts");
        title.getStyleClass().add("shortcuts-overlay-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button();
        close.setGraphic(new FontIcon(Codicons.CLOSE));
        close.getStyleClass().add("shortcuts-close-button");
        close.setOnAction(e -> hideOverlay());
        HBox header = new HBox(8, title, spacer, countLabel, close);
        header.setAlignment(Pos.CENTER_LEFT);
        countLabel.getStyleClass().add("shortcuts-overlay-count");

        searchField.setPromptText("Search by action, category or keys (e.g. save, ctrl shift)...");
        searchField.getStyleClass().add("command-palette-input");
        searchField.textProperty().addListener((obs, o, n) -> applyFilter(n));
        searchField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.DOWN) {
                list.requestFocus();
                list.getSelectionModel().selectFirst();
            }
        });

        list.getStyleClass().addAll("command-palette-list", "shortcuts-overlay-list");
        list.setPlaceholder(new Label("No matching shortcuts"));
        list.setFocusTraversable(true);
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Entry item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label action = new Label(item.action());
                action.getStyleClass().add("shortcut-overlay-action");
                Label category = new Label(item.category());
                category.getStyleClass().add("shortcut-overlay-category");
                Region gap = new Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                HBox row = new HBox(10, action, category, gap);
                row.setAlignment(Pos.CENTER_LEFT);
                if (!item.keys().isEmpty()) {
                    row.getChildren().add(new ShortcutBadge(item.keys()));
                }
                setText(null);
                setGraphic(row);
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);

        VBox box = new VBox(8, header, searchField, list);
        box.getStyleClass().addAll("command-palette-box", "shortcuts-overlay-box");
        box.setPadding(new Insets(12));
        box.setMaxSize(640, 500);
        StackPane.setAlignment(box, Pos.CENTER);
        getChildren().add(box);

        setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                hideOverlay();
                e.consume();
            }
        });
        setOnMousePressed(e -> {
            if (e.getTarget() == this) {
                hideOverlay();
            }
        });
    }

    public void openOverlay() {
        all.setAll(entriesSupplier.get().stream()
            .sorted(Comparator.comparing(Entry::category, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Entry::action, String.CASE_INSENSITIVE_ORDER))
            .toList());
        searchField.clear();
        applyFilter("");
        setVisible(true);
        setManaged(true);
        toFront();
        Platform.runLater(searchField::requestFocus);
    }

    public void hideOverlay() {
        if (!isVisible()) {
            return;
        }
        setVisible(false);
        setManaged(false);
        onClosed.run();
    }

    private void applyFilter(String query) {
        String q = query == null ? "" : query.trim();
        filtered.setPredicate(q.isEmpty() ? e -> true : e -> e.matches(q));
        countLabel.setText(filtered.size() + " of " + all.size());
    }
}