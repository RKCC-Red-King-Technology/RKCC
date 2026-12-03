package rkcc.studio.ui.components;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.workspace.FileSystemService;
import rkcc.studio.workspace.WorkspaceModel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Dynamic breadcrumb navigation bar displaying active document hierarchy relative to the workspace.
 */
public final class BreadcrumbBar extends HBox {

    private final Consumer<Path> onOpenFile;
    private final Consumer<Path> onRevealInExplorer;

    public BreadcrumbBar(Consumer<Path> onOpenFile, Consumer<Path> onRevealInExplorer) {
        this.onOpenFile = Objects.requireNonNull(onOpenFile, "onOpenFile must not be null");
        this.onRevealInExplorer = Objects.requireNonNull(onRevealInExplorer, "onRevealInExplorer must not be null");

        getStyleClass().add("breadcrumb-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(4);
        clear();
    }

    public void update(WorkspaceModel workspace, DocumentModel document) {
        getChildren().clear();
        if (document == null) {
            setVisible(false);
            setManaged(false);
            return;
        }
        setVisible(true);
        setManaged(true);

        Path file = document.filePath();
        if (file == null) {
            Label untitled = new Label(document.displayName() + "  (Unsaved buffer)");
            untitled.getStyleClass().add("breadcrumb-leaf-label");
            getChildren().add(untitled);
            return;
        }

        Optional<Path> rootOpt = workspace != null ? workspace.resolveContainingRoot(file) : Optional.empty();
        List<Path> segments = new ArrayList<>();
        if (rootOpt.isPresent()) {
            Path root = rootOpt.get();
            segments.add(root);
            Path rel = root.relativize(file);
            Path current = root;
            for (Path part : rel) {
                current = current.resolve(part);
                segments.add(current);
            }
        } else {
            if (file.getParent() != null) {
                segments.add(file.getParent());
            }
            segments.add(file);
        }

        for (int i = 0; i < segments.size(); i++) {
            if (i > 0) {
                FontIcon chevron = new FontIcon(Codicons.CHEVRON_RIGHT);
                chevron.getStyleClass().add("breadcrumb-separator");
                getChildren().add(chevron);
            }
            Path segPath = segments.get(i);
            boolean isLeaf = (i == segments.size() - 1);
            String labelText = segPath.getFileName() != null ? segPath.getFileName().toString() : segPath.toString();

            Button btn = new Button(labelText);
            btn.setMnemonicParsing(false);
            btn.getStyleClass().add(isLeaf ? "breadcrumb-leaf-button" : "breadcrumb-segment-button");
            if (isLeaf) {
                btn.setGraphic(FileIconProvider.forFilePath(segPath));
                btn.setOnAction(e -> onRevealInExplorer.accept(segPath));
            } else {
                btn.setOnAction(e -> showDirectoryPopup(btn, segPath));
            }
            getChildren().add(btn);
        }
    }

    public void clear() {
        getChildren().clear();
        setVisible(false);
        setManaged(false);
    }

    private void showDirectoryPopup(Button anchor, Path dir) {
        ContextMenu menu = new ContextMenu();
        MenuItem revealItem = new MenuItem("Reveal Folder in Explorer");
        revealItem.setGraphic(new FontIcon(Codicons.FOLDER_OPENED));
        revealItem.setOnAction(e -> onRevealInExplorer.accept(dir));
        menu.getItems().add(revealItem);

        try {
            List<Path> children = FileSystemService.listDirectoryChildren(dir, false);
            if (!children.isEmpty()) {
                menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
            }
            int count = 0;
            for (Path child : children) {
                if (count++ >= 25) {
                    break;
                }
                String name = child.getFileName() != null ? child.getFileName().toString() : child.toString();
                boolean isDir = Files.isDirectory(child);
                MenuItem item = new MenuItem(name);
                item.setGraphic(isDir
                    ? new FontIcon(Codicons.FOLDER)
                    : FileIconProvider.forFilePath(child));
                item.setOnAction(e -> {
                    if (isDir) {
                        onRevealInExplorer.accept(child);
                    } else {
                        onOpenFile.accept(child);
                    }
                });
                menu.getItems().add(item);
            }
        } catch (IOException ignored) {
        }
        menu.show(anchor, javafx.geometry.Side.BOTTOM, 0, 2);
    }
}
