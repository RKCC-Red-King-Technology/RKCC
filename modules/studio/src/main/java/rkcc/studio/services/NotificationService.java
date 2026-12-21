package rkcc.studio.services;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Centralized application event log and non-blocking notification dispatcher.
 */
public final class NotificationService {

    public enum Level {
        INFO,
        SUCCESS,
        WARNING,
        ERROR
    }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final ObservableList<String> outputLog = FXCollections.observableArrayList();
    private BiConsumer<Level, String> statusSink;

    public void setStatusSink(BiConsumer<Level, String> statusSink) {
        this.statusSink = statusSink;
    }

    public ObservableList<String> outputLog() {
        return outputLog;
    }

    public void notify(Level level, String message) {
        Objects.requireNonNull(level, "level must not be null");
        String safe = message != null ? message : "";
        String line = "[" + LocalTime.now().format(TIME_FMT) + "] [" + level.name() + "] " + safe;
        outputLog.add(line);
        if (outputLog.size() > 500) {
            outputLog.remove(0);
        }
        if (statusSink != null) {
            statusSink.accept(level, safe);
        }
    }

    public void clearLog() {
        outputLog.clear();
    }

    public record ToastAction(String label, Runnable handler) { }
    public record Toast(Level level, String title, String message, ToastAction action) { }

    private Consumer<Toast> toastSink;

    public void setToastSink(Consumer<Toast> toastSink) {
        this.toastSink = toastSink;
    }

    public void showSuccess(String message) {
        showToast(Level.SUCCESS, "Success", message, null);
    }

    public void showSuccess(String title, String message) {
        showToast(Level.SUCCESS, title, message, null);
    }

    public void showInfo(String title, String message) {
        showToast(Level.INFO, title, message, null);
    }

    public void showWarning(String title, String message, ToastAction action) {
        showToast(Level.WARNING, title, message, action);
    }

    public void showError(String title, String message, ToastAction action) {
        showToast(Level.ERROR, title, message, action);
    }

    public void showToast(Level level, String title, String message, ToastAction action) {
        Objects.requireNonNull(level, "level must not be null");
        String safeTitle = title != null ? title : "";
        String safeMessage = message != null ? message : "";
        notify(level, safeTitle + ": " + safeMessage); // keeps log and status bar in sync
        if (toastSink != null) {
            toastSink.accept(new Toast(level, safeTitle, safeMessage, action));
        }
    }
}
