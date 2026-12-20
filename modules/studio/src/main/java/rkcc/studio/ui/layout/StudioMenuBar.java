package rkcc.studio.ui.layout;

import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.ShortcutManager;
import rkcc.studio.commands.StudioCommand;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.workspace.RecentEntry;
import rkcc.studio.workspace.WorkspaceService;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Complete application menu bar organizing File, Edit, Selection, View, Go, Run, Terminal,
 * Extensions, and Help actions backed by {@link CommandRegistry}.
 */
public final class StudioMenuBar extends MenuBar {

    private final CommandRegistry commands;
    private final ShortcutManager shortcuts;
    private final WorkspaceService workspaceService;
    private final EditorPreferences preferences;
    private final Consumer<RecentEntry> onOpenRecent;

    private final Menu openRecentMenu = new Menu("Open Recent");
    private final CheckMenuItem autoSaveItem = new CheckMenuItem("Auto Save");
    private final CheckMenuItem focusModeItem = new CheckMenuItem("Focus Mode");
    private final CheckMenuItem fullScreenItem = new CheckMenuItem("Full Screen");

    private final MenuItem undoItem;
    private final MenuItem redoItem;
    private final MenuItem cutItem;
    private final MenuItem copyItem;
    private final MenuItem pasteItem;
    private final MenuItem selectAllItem;
    private final MenuItem saveItem;
    private final MenuItem saveAsItem;
    private final MenuItem saveAllItem;
    private final MenuItem closeEditorItem;
    private final MenuItem closeFolderItem;
    private final MenuItem navBackItem;
    private final MenuItem navForwardItem;
    private final MenuItem goToSymbolItem;

    public StudioMenuBar(
        CommandRegistry commands,
        ShortcutManager shortcuts,
        WorkspaceService workspaceService,
        EditorPreferences preferences,
        Consumer<RecentEntry> onOpenRecent
    ) {
        this.commands = Objects.requireNonNull(commands, "commands must not be null");
        this.shortcuts = Objects.requireNonNull(shortcuts, "shortcuts must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "workspaceService must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.onOpenRecent = Objects.requireNonNull(onOpenRecent, "onOpenRecent must not be null");

        getStyleClass().add("studio-menu-bar");

        this.saveItem = commandItem("Save", StudioCommands.SAVE);
        this.saveAsItem = commandItem("Save As...", StudioCommands.SAVE_AS);
        this.saveAllItem = commandItem("Save All", StudioCommands.SAVE_ALL);
        this.closeEditorItem = commandItem("Close Editor", StudioCommands.CLOSE_EDITOR);
        this.closeFolderItem = commandItem("Close Folder", StudioCommands.CLOSE_FOLDER);


        this.undoItem = commandItem("Undo", StudioCommands.UNDO);
        this.redoItem = commandItem("Redo", StudioCommands.REDO);
        this.cutItem = commandItem("Cut", StudioCommands.CUT);
        this.copyItem = commandItem("Copy", StudioCommands.COPY);
        this.pasteItem = commandItem("Paste", StudioCommands.PASTE);
        this.selectAllItem = commandItem("Select All", StudioCommands.SELECT_ALL);
        this.navBackItem = commandItem("Navigate Back", StudioCommands.NAVIGATE_BACK);
        this.navForwardItem = commandItem("Navigate Forward", StudioCommands.NAVIGATE_FORWARD);
        this.goToSymbolItem = commandItem("Go to Symbol...", StudioCommands.GO_TO_SYMBOL);

        getMenus().addAll(
            buildFileMenu(),
            buildEditMenu(),
            buildSelectionMenu(),
            buildViewMenu(),
            buildGoMenu(),
            buildRunMenu(),
            buildTerminalMenu(),
            buildExtensionsMenu(),
            buildHelpMenu()
        );
    }

    public void syncStates(boolean fullScreen) {
        saveItem.setDisable(!isCommandAvailable(StudioCommands.SAVE));
        saveAsItem.setDisable(!isCommandAvailable(StudioCommands.SAVE_AS));
        saveAllItem.setDisable(!isCommandAvailable(StudioCommands.SAVE_ALL));
        closeEditorItem.setDisable(!isCommandAvailable(StudioCommands.CLOSE_EDITOR));
        closeFolderItem.setDisable(!isCommandAvailable(StudioCommands.CLOSE_FOLDER));

        undoItem.setDisable(!isCommandAvailable(StudioCommands.UNDO));
        redoItem.setDisable(!isCommandAvailable(StudioCommands.REDO));
        cutItem.setDisable(!isCommandAvailable(StudioCommands.CUT));
        copyItem.setDisable(!isCommandAvailable(StudioCommands.COPY));
        pasteItem.setDisable(!isCommandAvailable(StudioCommands.PASTE));
        selectAllItem.setDisable(!isCommandAvailable(StudioCommands.SELECT_ALL));

        navBackItem.setDisable(!isCommandAvailable(StudioCommands.NAVIGATE_BACK));
        navForwardItem.setDisable(!isCommandAvailable(StudioCommands.NAVIGATE_FORWARD));
        goToSymbolItem.setDisable(!isCommandAvailable(StudioCommands.GO_TO_SYMBOL));

        autoSaveItem.setSelected(preferences.isAutoSave());
        focusModeItem.setSelected(preferences.isFocusMode());
        fullScreenItem.setSelected(fullScreen);
    }

    private boolean isCommandAvailable(String id) {
        return commands.find(id).map(StudioCommand::isAvailableNow).orElse(false);
    }

    private Menu buildFileMenu() {
        Menu file = new Menu("File");
        
        openRecentMenu.setOnShowing(e -> populateRecentMenu());
        populateRecentMenu();
        autoSaveItem.setSelected(preferences.isAutoSave());
        autoSaveItem.setOnAction(e -> commands.execute(StudioCommands.TOGGLE_AUTO_SAVE));

        MenuItem openFolderItem = commandItem("Open Folder...", StudioCommands.OPEN_FOLDER);
        openFolderItem.setText("Open Folder...  (Ctrl+K, Ctrl+O)");
        MenuItem saveAllCustom = saveAllItem;
        saveAllCustom.setAccelerator(null);
        saveAllCustom.setText("Save All  (Ctrl+K, S)");

        file.getItems().addAll(
            commandItem("New File", StudioCommands.NEW_FILE),
            commandItem("New Window", StudioCommands.NEW_WINDOW),
            new SeparatorMenuItem(),
            commandItem("Open File...", StudioCommands.OPEN_FILE),
            openFolderItem,
            commandItem("Add Folder to Workspace...", StudioCommands.ADD_FOLDER_TO_WORKSPACE),
            openRecentMenu,
            new SeparatorMenuItem(),
            saveItem,
            saveAsItem,
            saveAllCustom,
            new SeparatorMenuItem(),
            autoSaveItem,
            new SeparatorMenuItem(),
            closeEditorItem,
            closeFolderItem,
            new SeparatorMenuItem(),
            commandItem("Exit", StudioCommands.EXIT)
        );
        return file;
    }

    private void populateRecentMenu() {
        openRecentMenu.getItems().clear();
        List<RecentEntry> entries = workspaceService.recentEntries();
        if (entries.isEmpty()) {
            MenuItem empty = new MenuItem("No Recent Files or Folders");
            empty.setDisable(true);
            openRecentMenu.getItems().add(empty);
            return;
        }
        for (RecentEntry entry : entries) {
            MenuItem item = new MenuItem(entry.displayName() + "  —  " + entry.path());
            item.setGraphic(new FontIcon(
                entry.kind() == RecentEntry.EntryKind.FOLDER ? Codicons.FOLDER : Codicons.FILE_CODE));
              item.setOnAction(e -> {
                System.out.println("recent menu item clicked: " + entry);
                onOpenRecent.accept(entry);
            });
            openRecentMenu.getItems().add(item);
        }
    }

    private Menu buildEditMenu() {
        Menu edit = new Menu("Edit");
        edit.getItems().addAll(
            undoItem,
            redoItem,
            new SeparatorMenuItem(),
            cutItem,
            copyItem,
            pasteItem,
            selectAllItem,
            new SeparatorMenuItem(),
            commandItem("Find", StudioCommands.FIND),
            commandItem("Replace", StudioCommands.REPLACE),
            commandItem("Find in Files...", StudioCommands.FIND_IN_FILES),
            commandItem("Replace in Files...", StudioCommands.REPLACE_IN_FILES),
            new SeparatorMenuItem(),
            commandItem("Toggle Line Comment", StudioCommands.TOGGLE_LINE_COMMENT),
            commandItem("Toggle Block Comment", StudioCommands.TOGGLE_BLOCK_COMMENT),
            new SeparatorMenuItem(),
            commandItem("Insert Snippet...", StudioCommands.INSERT_SNIPPET),
            commandItem("Trim Trailing Whitespace", StudioCommands.TRIM_TRAILING_WHITESPACE),
            commandItem("Convert Indentation to Spaces", StudioCommands.CONVERT_INDENT_SPACES),
            commandItem("Convert Indentation to Tabs", StudioCommands.CONVERT_INDENT_TABS)
        );
        return edit;
    }

    private Menu buildSelectionMenu() {
        Menu selection = new Menu("Selection");
        selection.getItems().addAll(
            commandItem("Select All", StudioCommands.SELECT_ALL),
            commandItem("Expand Selection", StudioCommands.EXPAND_SELECTION),
            commandItem("Shrink Selection", StudioCommands.SHRINK_SELECTION),
            new SeparatorMenuItem(),
            commandItem("Duplicate Line", StudioCommands.DUPLICATE_LINE),
            commandItem("Move Line Up", StudioCommands.MOVE_LINE_UP),
            commandItem("Move Line Down", StudioCommands.MOVE_LINE_DOWN),
            commandItem("Delete Line", StudioCommands.DELETE_LINE),
            commandItem("Insert Line Above", StudioCommands.INSERT_LINE_ABOVE),
            commandItem("Insert Line Below", StudioCommands.INSERT_LINE_BELOW),
            new SeparatorMenuItem(),
            pendingItem("Add Cursor Above", "Pending"),
            pendingItem("Add Cursor Below", "Pending")
        );
        return selection;
    }

    private Menu buildViewMenu() {
        Menu view = new Menu("View");
        focusModeItem.setOnAction(e -> commands.execute(StudioCommands.FOCUS_MODE));
        fullScreenItem.setAccelerator(new KeyCodeCombination(KeyCode.F11));
        fullScreenItem.setOnAction(e -> commands.execute(StudioCommands.FULL_SCREEN));

        Menu foldingMenu = new Menu("Code Folding");
        foldingMenu.getItems().addAll(
            commandItem("Fold Block", StudioCommands.FOLD_BLOCK),
            commandItem("Unfold Block", StudioCommands.UNFOLD_BLOCK),
            commandItem("Fold All", StudioCommands.FOLD_ALL),
            commandItem("Unfold All", StudioCommands.UNFOLD_ALL)
        );

        view.getItems().addAll(
            commandItem("Command Palette...", StudioCommands.COMMAND_PALETTE),
            commandItem("Change Language Mode...", StudioCommands.CHANGE_LANGUAGE_MODE),
            new SeparatorMenuItem(),
            commandItem("Explorer", StudioCommands.VIEW_EXPLORER),
            commandItem("Search", StudioCommands.VIEW_SEARCH),
            commandItem("Source Control", StudioCommands.VIEW_SOURCE_CONTROL),
            commandItem("Extensions", StudioCommands.OPEN_EXTENSIONS),
            commandItem("Compiler Developer Tools", StudioCommands.VIEW_COMPILER_TOOLS),
            commandItem("Toggle Compiler Explorer", StudioCommands.TOGGLE_COMPILER_EXPLORER),
            commandItem("Run and Debug", StudioCommands.VIEW_RUN_DEBUG),
            new SeparatorMenuItem(),
            commandItem("Command Console", StudioCommands.DOCK_TERMINAL),
            commandItem("Problems", StudioCommands.DOCK_PROBLEMS),
            commandItem("Output", StudioCommands.DOCK_OUTPUT),
            commandItem("Compiler Output", StudioCommands.DOCK_DEBUG_CONSOLE),
            commandItem("Performance Dashboard", StudioCommands.DOCK_PERFORMANCE),
            commandItem("Benchmarks", StudioCommands.DOCK_BENCHMARKS),
            new SeparatorMenuItem(),
            commandItem("Split Editor Right", StudioCommands.SPLIT_EDITOR_HORIZONTAL),
            commandItem("Split Editor Down", StudioCommands.SPLIT_EDITOR_VERTICAL),
            commandItem("Move Tab to Next Group", StudioCommands.MOVE_TO_NEXT_GROUP),
            commandItem("Close Editor Group", StudioCommands.CLOSE_EDITOR_GROUP),
            new SeparatorMenuItem(),
            commandItem("Toggle Minimap", StudioCommands.TOGGLE_MINIMAP),
            commandItem("Toggle Sticky Scroll", StudioCommands.TOGGLE_STICKY_SCROLL),
            commandItem("Toggle Whitespace", StudioCommands.TOGGLE_WHITESPACE),
            commandItem("Toggle Indentation Guides", StudioCommands.TOGGLE_INDENT_GUIDES),
            foldingMenu,
            new SeparatorMenuItem(),
            focusModeItem,
            fullScreenItem,
            new SeparatorMenuItem(),
            commandItem("Zoom In", StudioCommands.ZOOM_IN),
            commandItem("Zoom Out", StudioCommands.ZOOM_OUT),
            commandItem("Reset Zoom", StudioCommands.ZOOM_RESET)
        );
        return view;
    }

    private Menu buildGoMenu() {
        Menu go = new Menu("Go");
        go.getItems().addAll(
            commandItem("Go to File...", StudioCommands.GO_TO_FILE),
            commandItem("Go to Line...", StudioCommands.GO_TO_LINE),
            commandItem("Jump to Matching Bracket", StudioCommands.JUMP_TO_BRACKET),
            goToSymbolItem,
            pendingItem("Go to Definition", "Milestone 05"),
            pendingItem("Go to References", "Milestone 05"),
            new SeparatorMenuItem(),
            navBackItem,
            navForwardItem
        );
        return go;
    }

    private Menu buildRunMenu() {
        Menu run = new Menu("Run");
        run.getItems().addAll(
            commandItem("New Java / RKCC Project...", StudioCommands.COMPILER_NEW_PROJECT),
            new SeparatorMenuItem(),
            commandItem("Compile Active File", StudioCommands.COMPILER_COMPILE),
            commandItem("Run Last Build", StudioCommands.COMPILER_RUN),
            commandItem("Compile and Run", StudioCommands.COMPILER_COMPILE_AND_RUN),
            commandItem("Stop Running Process", StudioCommands.COMPILER_STOP),
            new SeparatorMenuItem(),
            commandItem("Clean Build Artifacts", StudioCommands.COMPILER_CLEAN),
            commandItem("Rebuild Active File", StudioCommands.COMPILER_REBUILD),
            new SeparatorMenuItem(),
            commandItem("Run Accelerated Compilation", StudioCommands.COMPILER_ACCELERATE),
            commandItem("Run Optimized Compilation", StudioCommands.COMPILER_OPTIMIZE),
            commandItem("Run Benchmark...", StudioCommands.COMPILER_BENCHMARK),
            new SeparatorMenuItem(),
            commandItem("Detect Toolchain...", StudioCommands.COMPILER_TOOLCHAIN),
            commandItem("Compiler Developer Settings...", StudioCommands.COMPILER_SETTINGS),
            pendingItem("Step Debugger (M13 DAP)", "Milestone 13")
        );
        return run;
    }

    private Menu buildTerminalMenu() {
        Menu terminal = new Menu("Terminal");
        terminal.getItems().addAll(
            commandItem("Open Command Console (Non-PTY)", StudioCommands.DOCK_TERMINAL),
            pendingItem("Full OS PTY Terminal", "Milestone 10"),
            pendingItem("Split Terminal", "Milestone 10")
        );
        return terminal;
    }

    private Menu buildExtensionsMenu() {
        Menu extensions = new Menu("Extensions");
        extensions.getItems().addAll(
            commandItem("Install from VSIX...", StudioCommands.EXTENSIONS_INSTALL_VSIX),
            commandItem("Import Local Extension...", StudioCommands.EXTENSIONS_IMPORT_LOCAL),
            commandItem("Inspect VSIX Package (Read-Only)...", StudioCommands.EXTENSIONS_INSPECT_VSIX),
            new SeparatorMenuItem(),
            commandItem("Discover Local Extensions", StudioCommands.EXTENSIONS_DISCOVER),
            commandItem("Refresh Installed Extensions", StudioCommands.EXTENSIONS_REFRESH_INSTALLED),
            commandItem("Import Extension Inventory...", StudioCommands.EXTENSIONS_IMPORT_INVENTORY),
            new SeparatorMenuItem(),
            commandItem("Installed Extensions", StudioCommands.EXTENSIONS_INSTALLED),
            commandItem("Enabled Extensions", StudioCommands.EXTENSIONS_ENABLED),
            commandItem("Disabled Extensions", StudioCommands.EXTENSIONS_DISABLED),
            commandItem("Captured Extensions", StudioCommands.EXTENSIONS_BROWSE),
            commandItem("Show Extension Compatibility", StudioCommands.EXTENSIONS_COMPATIBILITY),
            new SeparatorMenuItem(),
            commandItem("Manage Extension Themes...", StudioCommands.EXTENSIONS_MANAGE_THEMES),
            commandItem("Open Extension Storage Folder", StudioCommands.EXTENSIONS_OPEN_DIRECTORY),
            commandItem("Open Extension Settings", StudioCommands.EXTENSIONS_SETTINGS),
            commandItem("Manage Extensions", StudioCommands.OPEN_EXTENSIONS)
        );
        return extensions;
    }

    private Menu buildHelpMenu() {
        Menu help = new Menu("Help");
        help.getItems().addAll(
            commandItem("Welcome", StudioCommands.HELP_WELCOME),
            commandItem("Getting Started", StudioCommands.HELP_GETTING_STARTED),
            commandItem("Keyboard Shortcuts", StudioCommands.HELP_KEYBOARD_SHORTCUTS),
            commandItem("Documentation", StudioCommands.HELP_DOCUMENTATION),
            new SeparatorMenuItem(),
            commandItem("Report an Issue", StudioCommands.HELP_REPORT_ISSUE),
            commandItem("About RKCC Studio", StudioCommands.HELP_ABOUT)
        );
        return help;
    }

    private MenuItem commandItem(String label, String commandId) {
        MenuItem item = new MenuItem(label);
        shortcuts.bindingFor(commandId).ifPresent(item::setAccelerator);
        item.setOnAction(e -> commands.execute(commandId));
        return item;
    }

    private static MenuItem pendingItem(String label, String milestone) {
        MenuItem item = new MenuItem(label + "  [" + milestone + "]");
        item.setDisable(true);
        return item;
    }
}
