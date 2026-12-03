package rkcc.studio.ui.components;

import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.workspace.FileTreeModel;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Provides distinct Midnight Violet vector icons for directories, symlinks, and source file types.
 */
public final class FileIconProvider {

    private FileIconProvider() {
    }

    public static FontIcon forTreeNode(FileTreeModel node, boolean expanded) {
        if (node.symbolicLink()) {
            FontIcon icon = new FontIcon(
                node.directory() ? Codicons.FILE_SYMLINK_DIRECTORY : Codicons.FILE_SYMLINK_FILE);
            icon.getStyleClass().add("file-icon-symlink");
            return icon;
        }
        if (node.directory()) {
            Codicons code = node.workspaceRoot()
                ? (expanded ? Codicons.ROOT_FOLDER_OPENED : Codicons.ROOT_FOLDER)
                : (expanded ? Codicons.FOLDER_OPENED : Codicons.FOLDER);
            FontIcon icon = new FontIcon(code);
            icon.getStyleClass().add(node.workspaceRoot() ? "file-icon-root" : "file-icon-folder");
            return icon;
        }
        return forFilePath(node.path());
    }

    public static FontIcon forFilePath(Path path) {
        if (path == null || path.getFileName() == null) {
            FontIcon icon = new FontIcon(Codicons.FILE);
            icon.getStyleClass().add("file-icon-default");
            return icon;
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 && dot < name.length() - 1 ? name.substring(dot + 1) : "";

        return switch (ext) {
            case "java" -> styled(Codicons.FILE_CODE, "file-icon-java");
            case "py", "pyi" -> styled(Codicons.FILE_CODE, "file-icon-python");
            case "c", "h", "cpp", "cc", "cxx", "hpp" -> styled(Codicons.FILE_CODE, "file-icon-c");
            case "json" -> styled(Codicons.JSON, "file-icon-json");
            case "md", "markdown" -> styled(Codicons.MARKDOWN, "file-icon-markdown");
            case "xml", "pom", "fxml", "yml", "yaml", "properties", "css", "sh", "ps1" ->
                styled(Codicons.FILE_CODE, "file-icon-config");
            case "png", "jpg", "jpeg", "gif", "svg" -> styled(Codicons.FILE_MEDIA, "file-icon-media");
            case "pdf" -> styled(Codicons.FILE_PDF, "file-icon-pdf");
            case "zip", "jar", "vsix", "tar", "gz" -> styled(Codicons.FILE_ZIP, "file-icon-archive");
            case "exe", "dll", "class", "bin" -> styled(Codicons.FILE_BINARY, "file-icon-binary");
            default -> styled(Codicons.FILE, "file-icon-default");
        };
    }

    private static FontIcon styled(Codicons code, String styleClass) {
        FontIcon icon = new FontIcon(code);
        icon.getStyleClass().addAll("file-icon-base", styleClass);
        return icon;
    }
}
