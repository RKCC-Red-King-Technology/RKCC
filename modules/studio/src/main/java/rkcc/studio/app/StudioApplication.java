package rkcc.studio.app;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import rkcc.studio.services.ServiceRegistry;
import rkcc.studio.settings.StudioSettings;
import rkcc.studio.ui.MainShell;
import javafx.scene.input.KeyCombination;   

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Primary JavaFX Application entry point for RKCC Studio.
 */
public final class StudioApplication extends Application {

    @Override
    public void start(Stage primaryStage) {
        launchWindow(primaryStage, getParameters().getRaw());
    }

    public static void openNewWindow() {
        Stage window = new Stage();
        launchWindow(window, List.of());
    }

    private static void launchWindow(Stage stage, List<String> rawArgs) {
        ServiceRegistry services = ServiceRegistry.createDefault();
        StudioSettings settings = services.settings();

        stage.initStyle(StageStyle.DECORATED);
        stage.setTitle(StudioMetadata.APP_NAME);
        stage.setFullScreenExitHint("Press F11 to exit full screen");
        stage.setFullScreenExitKeyCombination(KeyCombination.NO_MATCH); // stop ESC from exiting; F11 and the button handle it
        stage.setMinWidth(settings.minimumWidth());
        stage.setMinHeight(settings.minimumHeight());

        MainShell shell = new MainShell(stage, services);
        Scene scene = new Scene(shell, settings.defaultWidth(), settings.defaultHeight());
        services.themeManager().attachScene(scene);

        services.shortcutManager().attachToScene(
            scene,
            services.commandRegistry(),
            shell::isEditorFocused,
            shell::isExplorerFocused,
            shell::onChordArmed,
            shell::onChordCleared
        );

        shell.restoreSessionOnStartup(stage, rawArgs == null || rawArgs.isEmpty());
        services.themeManager().apply(scene, services.preferences().selectedThemeId());

        stage.setOnCloseRequest(event -> {
            if (!shell.confirmWindowClose()) {
                event.consume();
            }
        });

        stage.setScene(scene);
        stage.centerOnScreen();
        stage.show();

        applyStartupParameters(shell, rawArgs);
    }

    private static void applyStartupParameters(MainShell shell, List<String> rawArgs) {
        if (rawArgs == null || rawArgs.isEmpty()) {
            return;
        }
        Platform.runLater(() -> {
            for (String arg : rawArgs) {
                if ("--new-file".equals(arg)) {
                    shell.newFileAction();
                } else if ("--extensions".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.OPEN_EXTENSIONS);
                } else if ("--compat".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.EXTENSIONS_COMPATIBILITY);
                } else if ("--dock".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.TOGGLE_DOCK);
                } else if ("--search".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.FIND_IN_FILES);
                } else if ("--quick-open".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.GO_TO_FILE);
                } else if ("--split".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.SPLIT_EDITOR_HORIZONTAL);
                } else if ("--snippets".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.INSERT_SNIPPET);
                } else if ("--settings".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.OPEN_SETTINGS);
                } else if ("--compiler".equals(arg)) {
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.VIEW_COMPILER_TOOLS);
                    shell.services().commandRegistry().execute(rkcc.studio.commands.StudioCommands.TOGGLE_COMPILER_EXPLORER);
                } else {
                    Path candidate = Path.of(arg).toAbsolutePath().normalize();
                    if (Files.isDirectory(candidate)) {
                        if (shell.services().workspaceManager().currentWorkspace().isEmpty()) {
                            shell.openFolderPath(candidate);
                        } else {
                            shell.addFolderPath(candidate);
                        }
                    } else if (Files.isRegularFile(candidate)) {
                        shell.openFilePath(candidate);
                    }
                }
            }
        });
    }
}
