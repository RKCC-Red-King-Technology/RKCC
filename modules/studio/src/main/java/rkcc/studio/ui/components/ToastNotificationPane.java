package rkcc.studio.ui.components;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.services.NotificationService;

/** Floating, non-blocking toast stack anchored to the bottom-right of the shell. */
public final class ToastNotificationPane extends VBox {

    private static final int MAX_VISIBLE = 4;

    public ToastNotificationPane() {
        getStyleClass().add("toast-pane");
        setSpacing(8);
        setAlignment(Pos.BOTTOM_RIGHT);
        setPickOnBounds(false); // clicks pass through empty areas to the editor
        setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        StackPane.setAlignment(this, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(this, new Insets(0, 16, 40, 0)); // clears the status bar
    }

    public void show(NotificationService.Toast toast) {
        Node card = buildCard(toast);
        getChildren().add(card);
        while (getChildren().size() > MAX_VISIBLE) {
            getChildren().remove(0);
        }
        double seconds = switch (toast.level()) {
            case SUCCESS -> 4;
            case INFO -> 5;
            case WARNING -> 8;
            case ERROR -> 0; // stays until dismissed
        };
        if (seconds > 0) {
            PauseTransition timer = new PauseTransition(Duration.seconds(seconds));
            timer.setOnFinished(e -> dismiss(card));
            card.setOnMouseEntered(e -> timer.pause());
            card.setOnMouseExited(e -> timer.play());
            timer.play();
        }
    }

    private Node buildCard(NotificationService.Toast toast) {
        FontIcon icon = new FontIcon(switch (toast.level()) {
            case SUCCESS -> Codicons.CHECK;
            case ERROR -> Codicons.ERROR;
            case WARNING -> Codicons.WARNING;
            case INFO -> Codicons.INFO;
        });
        icon.getStyleClass().add("toast-icon");

        Label title = new Label(toast.title());
        title.getStyleClass().add("toast-title");
        Label message = new Label(toast.message());
        message.getStyleClass().add("toast-message");
        message.setWrapText(true);

        VBox text = new VBox(3, title, message);
        text.setFillWidth(true);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button close = new Button();
        close.setGraphic(new FontIcon(Codicons.CLOSE));
        close.getStyleClass().add("toast-close-button");

        HBox top = new HBox(10, icon, text, close);
        top.setAlignment(Pos.TOP_LEFT);

        VBox card = new VBox(8, top);
        card.getStyleClass().addAll("toast-card", "toast-" + toast.level().name().toLowerCase());
        card.setPrefWidth(340);
        card.setMaxWidth(340);

        if (toast.action() != null) {
            Button action = new Button(toast.action().label());
            action.getStyleClass().add("toast-action-button");
            action.setOnAction(e -> {
                dismiss(card);
                toast.action().handler().run();
            });
            HBox row = new HBox(action);
            row.setAlignment(Pos.CENTER_RIGHT);
            card.getChildren().add(row);
        }
        close.setOnAction(e -> dismiss(card));
        return card;
    }

    private void dismiss(Node card) {
        if (!getChildren().contains(card)) {
            return;
        }
        FadeTransition fade = new FadeTransition(Duration.millis(180), card);
        fade.setToValue(0);
        fade.setOnFinished(e -> getChildren().remove(card));
        fade.play();
    }
}