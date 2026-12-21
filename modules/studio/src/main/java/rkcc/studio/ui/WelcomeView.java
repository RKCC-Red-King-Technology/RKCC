package rkcc.studio.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.ui.components.ActionRowButton;
import rkcc.studio.ui.components.ShortcutBadge;
import rkcc.studio.ui.components.StudioLogo;
import rkcc.studio.workspace.RecentEntry;
import rkcc.studio.workspace.WorkspaceSummary;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Initial Midnight Violet welcome screen presenting branding, primary actions,
 * honest empty/populated recent projects, and keyboard shortcut references.
 */
public final class WelcomeView extends ScrollPane {

    private final VBox activeWorkspaceBanner = new VBox(6);
    private final Label workspaceTitleLabel = new Label();
    private final Label workspacePathLabel = new Label();
    private final Label workspaceStatsLabel = new Label();

    private final VBox recentListContainer = new VBox(6);
    private final Button clearRecentButton = new Button("Clear");

    private final Consumer<RecentEntry> onOpenRecent;
    private Runnable onNewJavaProject = () -> {};
    private Runnable onCompilerSetup = () -> {};
    private Runnable onCreateJavaFile = () -> {};
    private Runnable onOpenSampleJava = () -> {};
    private Runnable onShowShortcuts = () -> {};

    public WelcomeView(
        Runnable onNewFile,
        Runnable onOpenFile,
        Runnable onOpenFolder,
        Runnable onCloseFolder,
        Runnable onClearRecent,
        Consumer<RecentEntry> onOpenRecent
    ) {
        Objects.requireNonNull(onNewFile, "onNewFile must not be null");
        Objects.requireNonNull(onOpenFile, "onOpenFile must not be null");
        Objects.requireNonNull(onOpenFolder, "onOpenFolder must not be null");
        Objects.requireNonNull(onCloseFolder, "onCloseFolder must not be null");
        Objects.requireNonNull(onClearRecent, "onClearRecent must not be null");
        this.onOpenRecent = Objects.requireNonNull(onOpenRecent, "onOpenRecent must not be null");

        getStyleClass().add("welcome-scroll");
        setFitToWidth(true);
        setFitToHeight(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        VBox content = new VBox(20);
        content.getStyleClass().add("welcome-container");
        content.setMaxWidth(980);
        content.setAlignment(Pos.TOP_LEFT);

        content.getChildren().addAll(
            buildHeroSection(),
            buildActiveWorkspaceBanner(onCloseFolder),
            buildColumns(onNewFile, onOpenFile, onOpenFolder, onClearRecent)
        );

        StackPane centeringWrapper = new StackPane(content);
        centeringWrapper.setAlignment(Pos.TOP_CENTER);
        centeringWrapper.getStyleClass().add("studio-shell");
        setContent(centeringWrapper);

        setActiveWorkspace(null);
        setRecentEntries(List.of());
    }

    public void setCompilerActions(Runnable onNewJavaProject, Runnable onCompilerSetup) {
        this.onNewJavaProject = onNewJavaProject != null ? onNewJavaProject : () -> {};
        this.onCompilerSetup = onCompilerSetup != null ? onCompilerSetup : () -> {};
    }

    public void setQuickStartActions(Runnable onCreateJavaFile, Runnable onOpenSampleJava, Runnable onShowShortcuts) {
        this.onCreateJavaFile = onCreateJavaFile != null ? onCreateJavaFile : () -> {};
        this.onOpenSampleJava = onOpenSampleJava != null ? onOpenSampleJava : () -> {};
        this.onShowShortcuts = onShowShortcuts != null ? onShowShortcuts : () -> {};
    }

    private HBox buildHeroSection() {
        StudioLogo logo = new StudioLogo(56);

        Label titleLabel = new Label(StudioMetadata.APP_NAME);
        titleLabel.getStyleClass().add("welcome-title");

        Label versionLabel = new Label("v" + StudioMetadata.APP_VERSION);
        versionLabel.getStyleClass().add("welcome-version-inline");

        HBox titleLine = new HBox(12, titleLabel, versionLabel);
        titleLine.setAlignment(Pos.BASELINE_LEFT);

        Label welcomeHeading = new Label("Welcome");
        welcomeHeading.getStyleClass().add("welcome-heading");

        Label subtitleLabel = new Label(
            "Extensible desktop code editor for Java, C, C++, and Python.");
        subtitleLabel.getStyleClass().add("welcome-subtitle");
        subtitleLabel.setWrapText(true);

        VBox textStack = new VBox(4, titleLine, welcomeHeading, subtitleLabel);
        textStack.setAlignment(Pos.CENTER_LEFT);

        HBox hero = new HBox(20, logo, textStack);
        hero.getStyleClass().add("welcome-hero");
        hero.setAlignment(Pos.CENTER_LEFT);
        return hero;
    }

    private VBox buildActiveWorkspaceBanner(Runnable onCloseFolder) {
        activeWorkspaceBanner.getStyleClass().add("active-workspace-banner");

        FontIcon folderIcon = new FontIcon(Codicons.ROOT_FOLDER_OPENED);
        folderIcon.getStyleClass().add("action-row-icon");

        workspaceTitleLabel.getStyleClass().add("action-row-title");
        workspaceStatsLabel.getStyleClass().add("action-row-subtitle");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button closeButton = new Button("Close Folder");
        closeButton.getStyleClass().add("header-action-button");
        closeButton.setOnAction(e -> onCloseFolder.run());

        HBox topRow = new HBox(10, folderIcon, workspaceTitleLabel, spacer, closeButton);
        topRow.setAlignment(Pos.CENTER_LEFT);

        workspacePathLabel.getStyleClass().add("recent-entry-path");
        workspacePathLabel.setWrapText(true);

        activeWorkspaceBanner.getChildren().addAll(topRow, workspacePathLabel, workspaceStatsLabel);
        return activeWorkspaceBanner;
    }

    private GridPane buildColumns(
        Runnable onNewFile,
        Runnable onOpenFile,
        Runnable onOpenFolder,
        Runnable onClearRecent
    ) {
        GridPane grid = new GridPane();
        grid.setHgap(28);
        grid.setVgap(20);

        ColumnConstraints leftCol = new ColumnConstraints();
        leftCol.setPercentWidth(52);
        leftCol.setHgrow(Priority.ALWAYS);

        ColumnConstraints rightCol = new ColumnConstraints();
        rightCol.setPercentWidth(48);
        rightCol.setHgrow(Priority.ALWAYS);

        grid.getColumnConstraints().addAll(leftCol, rightCol);

        VBox startColumn = buildStartColumn(onNewFile, onOpenFile, onOpenFolder);
        VBox rightColumn = buildRightColumn(onClearRecent);

        grid.add(startColumn, 0, 0);
        grid.add(rightColumn, 1, 0);
        return grid;
    }

    private VBox buildStartColumn(
        Runnable onNewFile,
        Runnable onOpenFile,
        Runnable onOpenFolder
    ) {
        Label startHeading = new Label("Start");
        startHeading.getStyleClass().add("section-heading");

        ActionRowButton newFileRow = new ActionRowButton(
            Codicons.NEW_FILE,
            "New File",
            "Create a new untitled editing buffer",
            "Ctrl+N",
            true,
            onNewFile
        );

        ActionRowButton openFileRow = new ActionRowButton(
            Codicons.GO_TO_FILE,
            "Open File...",
            "Open a local source or text file",
            "Ctrl+O",
            true,
            onOpenFile
        );

        ActionRowButton openFolderRow = new ActionRowButton(
            Codicons.FOLDER_OPENED,
            "Open Folder...",
            "Select a workspace directory",
            "Ctrl+k, O",
            true,
            onOpenFolder
        );

        ActionRowButton newProjectRow = new ActionRowButton(
            Codicons.PACKAGE,
            "New Java / RKCC Project...",
            "Create portable Java project configured for RKCC or JDK",
            "",
            true,
            () -> onNewJavaProject.run()
        );

        ActionRowButton compilerSetupRow = new ActionRowButton(
            Codicons.TOOLS,
            "Compiler Setup & Toolchain",
            "Configure local RKCC compiler paths, acceleration, and benchmarks",
            "",
            true,
            () -> onCompilerSetup.run()
        );

        Label upcomingHeading = new Label("Upcoming Integrations");
        upcomingHeading.getStyleClass().add("section-subheading");
        VBox.setMargin(upcomingHeading, new javafx.geometry.Insets(10, 0, 0, 0));

        ActionRowButton cloneRepoRow = new ActionRowButton(
            Codicons.GIT_PULL_REQUEST,
            "Clone Git Repository",
            "JGit repository integration planned for a later milestone",
            "Pending",
            false,
            null
        );

        ActionRowButton neovimRow = new ActionRowButton(
            Codicons.TERMINAL,
            "Connect Neovim Runtime",
            "Neovim RPC integration planned for a later milestone",
            "Pending",
            false,
            null
        );

        ActionRowButton createJavaRow = new ActionRowButton(
            Codicons.FILE_CODE, "Create Java File",
            "Pick a name and get a ready-to-run Java class", "", true,
            () -> onCreateJavaFile.run());

        ActionRowButton sampleJavaRow = new ActionRowButton(
            Codicons.CODE, "Open Sample Java File",
            "Open a Hello World example you can compile right away", "", true,
            () -> onOpenSampleJava.run());

        ActionRowButton shortcutsRow = new ActionRowButton(
            Codicons.BOOK, "Keyboard Shortcuts",
            "Search every shortcut in RKCC Studio", "", true,
            () -> onShowShortcuts.run());
        return new VBox(
            8,
            startHeading,
            createJavaRow,
            sampleJavaRow,
            shortcutsRow,
            newFileRow,
            openFileRow,
            openFolderRow,
            newProjectRow,
            compilerSetupRow,
            upcomingHeading,
            cloneRepoRow,
            neovimRow
        );
    }

    private VBox buildRightColumn(Runnable onClearRecent) {
        Label recentHeading = new Label("Recent Projects");
        recentHeading.getStyleClass().add("section-heading");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        clearRecentButton.getStyleClass().add("subtle-link-button");
        clearRecentButton.setOnAction(e -> onClearRecent.run());

        HBox recentHeader = new HBox(8, recentHeading, spacer, clearRecentButton);
        recentHeader.setAlignment(Pos.CENTER_LEFT);

        VBox recentPanel = new VBox(recentListContainer);
        recentPanel.getStyleClass().add("surface-panel");

        Label shortcutsHeading = new Label("Keyboard Shortcuts");
        shortcutsHeading.getStyleClass().add("section-heading");
        VBox.setMargin(shortcutsHeading, new javafx.geometry.Insets(12, 0, 0, 0));

        VBox shortcutsPanel = buildShortcutsPanel();

        return new VBox(8, recentHeader, recentPanel, shortcutsHeading, shortcutsPanel);
    }

    private VBox buildShortcutsPanel() {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("surface-panel");
        panel.getChildren().addAll(
            shortcutRow("New File", "Ctrl+N"),
            shortcutRow("Open File", "Ctrl+K, O"),
            shortcutRow("Open Folder", "Ctrl+Shift+O"),
            shortcutRow("Save Document", "Ctrl+S"),
            shortcutRow("Return to Welcome", "Esc")
        );

            Button viewAll = new Button("View All Shortcuts");
    viewAll.getStyleClass().add("header-action-button");
    viewAll.setOnAction(e -> onShowShortcuts.run());
    panel.getChildren().add(viewAll);
            return panel;
        }

    private static HBox shortcutRow(String labelText, String shortcutText) {
        Label actionLabel = new Label(labelText);
        actionLabel.getStyleClass().add("action-row-subtitle");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(10, actionLabel, spacer, new ShortcutBadge(shortcutText));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    public void setActiveWorkspace(WorkspaceSummary summary) {
        boolean hasWorkspace = summary != null;
        activeWorkspaceBanner.setVisible(hasWorkspace);
        activeWorkspaceBanner.setManaged(hasWorkspace);
        if (hasWorkspace) {
            workspaceTitleLabel.setText("Active Folder: " + summary.name());
            workspacePathLabel.setText(summary.rootPath().toString());
            workspaceStatsLabel.setText(
                summary.immediateFileCount() + " files · "
                + summary.immediateDirectoryCount() + " folders in root"
            );
        }
    }

    public void setRecentEntries(List<RecentEntry> entries) {
        recentListContainer.getChildren().clear();
        boolean hasEntries = entries != null && !entries.isEmpty();
        clearRecentButton.setVisible(hasEntries);
        clearRecentButton.setManaged(hasEntries);

        if (!hasEntries) {
            FontIcon emptyIcon = new FontIcon(Codicons.FOLDER_OPENED);
            emptyIcon.getStyleClass().add("empty-state-icon");

            Label emptyTitle = new Label("No recent projects yet");
            emptyTitle.getStyleClass().add("empty-state-title");

            Label emptyBody = new Label(
                "Open a folder or file to populate your local workspace history.");
            emptyBody.getStyleClass().add("empty-state-body");
            emptyBody.setWrapText(true);

            VBox emptyBox = new VBox(6, emptyIcon, emptyTitle, emptyBody);
            emptyBox.setAlignment(Pos.CENTER_LEFT);
            recentListContainer.getChildren().add(emptyBox);
            return;
        }

        for (RecentEntry entry : entries) {
            recentListContainer.getChildren().add(buildRecentRow(entry));
        }
    }

    private Button buildRecentRow(RecentEntry entry) {
        Button button = new Button();
        button.setMaxWidth(Double.MAX_VALUE);
        button.getStyleClass().add("recent-entry-button");

        FontIcon icon = new FontIcon(
            entry.kind() == RecentEntry.EntryKind.FOLDER ? Codicons.FOLDER : Codicons.FILE_CODE);
        icon.getStyleClass().add("recent-entry-icon");

        Label nameLabel = new Label(entry.displayName());
        nameLabel.getStyleClass().add("recent-entry-name");

        Label pathLabel = new Label(entry.path().toString());
        pathLabel.getStyleClass().add("recent-entry-path");

        VBox textColumn = new VBox(1, nameLabel, pathLabel);
        textColumn.setAlignment(Pos.CENTER_LEFT);

        HBox row = new HBox(10, icon, textColumn);
        row.setAlignment(Pos.CENTER_LEFT);
        button.setGraphic(row);
        button.setOnAction(e -> onOpenRecent.accept(entry));
        return button;
    }
}
