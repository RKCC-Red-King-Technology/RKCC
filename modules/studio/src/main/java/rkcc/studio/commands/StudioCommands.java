package rkcc.studio.commands;

/**
 * Canonical command IDs shared across menus, shortcuts, context menus, and Command Palette.
 */
public final class StudioCommands {

    public static final String NEW_FILE = "studio.file.new";
    public static final String NEW_WINDOW = "studio.file.newWindow";
    public static final String OPEN_FILE = "studio.file.open";
    public static final String OPEN_FOLDER = "studio.workspace.openFolder";
    public static final String ADD_FOLDER_TO_WORKSPACE = "studio.workspace.addFolder";
    public static final String SAVE = "studio.file.save";
    public static final String SAVE_AS = "studio.file.saveAs";
    public static final String SAVE_ALL = "studio.file.saveAll";
    public static final String TOGGLE_AUTO_SAVE = "studio.file.autoSave";
    public static final String CLOSE_EDITOR = "studio.file.closeEditor";
    public static final String CLOSE_OTHER_EDITORS = "studio.file.closeOthers";
    public static final String CLOSE_ALL_EDITORS = "studio.file.closeAll";
    public static final String CLOSE_FOLDER = "studio.workspace.closeFolder";
    public static final String EXIT = "studio.app.exit";

    public static final String UNDO = "studio.edit.undo";
    public static final String REDO = "studio.edit.redo";
    public static final String REDO_ALT = "studio.edit.redoAlt";
    public static final String CUT = "studio.edit.cut";
    public static final String COPY = "studio.edit.copy";
    public static final String PASTE = "studio.edit.paste";
    public static final String SELECT_ALL = "studio.edit.selectAll";
    public static final String FIND = "studio.edit.find";
    public static final String REPLACE = "studio.edit.replace";
    public static final String FIND_IN_FILES = "studio.edit.findInFiles";
    public static final String REPLACE_IN_FILES = "studio.edit.replaceInFiles";
    public static final String TOGGLE_LINE_COMMENT = "studio.edit.toggleLineComment";
    public static final String TOGGLE_BLOCK_COMMENT = "studio.edit.toggleBlockComment";
    public static final String DELETE_LINE = "studio.edit.deleteLine";
    public static final String INSERT_LINE_ABOVE = "studio.edit.insertLineAbove";
    public static final String INSERT_LINE_BELOW = "studio.edit.insertLineBelow";
    public static final String TRIM_TRAILING_WHITESPACE = "studio.edit.trimTrailingWhitespace";
    public static final String CONVERT_INDENT_SPACES = "studio.edit.convertIndentSpaces";
    public static final String CONVERT_INDENT_TABS = "studio.edit.convertIndentTabs";
    public static final String INSERT_SNIPPET = "studio.edit.insertSnippet";

    public static final String EXPAND_SELECTION = "studio.selection.expand";
    public static final String SHRINK_SELECTION = "studio.selection.shrink";
    public static final String DUPLICATE_LINE = "studio.selection.duplicateLine";
    public static final String MOVE_LINE_UP = "studio.selection.moveLineUp";
    public static final String MOVE_LINE_DOWN = "studio.selection.moveLineDown";

    public static final String JUMP_TO_BRACKET = "studio.go.matchingBracket";
    public static final String FOLD_BLOCK = "studio.editor.fold";
    public static final String UNFOLD_BLOCK = "studio.editor.unfold";
    public static final String FOLD_ALL = "studio.editor.foldAll";
    public static final String UNFOLD_ALL = "studio.editor.unfoldAll";
    public static final String CHANGE_LANGUAGE_MODE = "studio.editor.changeLanguage";
    public static final String TOGGLE_MINIMAP = "studio.view.toggleMinimap";
    public static final String TOGGLE_WHITESPACE = "studio.view.toggleWhitespace";
    public static final String TOGGLE_INDENT_GUIDES = "studio.view.toggleIndentGuides";
    public static final String TOGGLE_STICKY_SCROLL = "studio.view.toggleStickyScroll";
    public static final String SPLIT_EDITOR_HORIZONTAL = "studio.view.splitHorizontal";
    public static final String SPLIT_EDITOR_VERTICAL = "studio.view.splitVertical";
    public static final String OPEN_TO_SIDE = "studio.view.openToSide";
    public static final String MOVE_TO_NEXT_GROUP = "studio.view.moveToNextGroup";
    public static final String CLOSE_EDITOR_GROUP = "studio.view.closeGroup";

    public static final String COMMAND_PALETTE = "studio.view.commandPalette";
    public static final String VIEW_EXPLORER = "studio.view.explorer";
    public static final String VIEW_SEARCH = "studio.view.search";
    public static final String VIEW_SOURCE_CONTROL = "studio.view.sourceControl";
    public static final String VIEW_RUN_DEBUG = "studio.view.runDebug";
    public static final String OPEN_EXTENSIONS = "studio.view.extensions";
    public static final String VIEW_COMPILER_TOOLS = "studio.view.compilerTools";
    public static final String OPEN_SETTINGS = "studio.view.settings";
    public static final String TOGGLE_SIDEBAR = "studio.view.toggleSidebar";
    public static final String TOGGLE_DOCK = "studio.view.toggleDock";
    public static final String DOCK_PROBLEMS = "studio.view.problems";
    public static final String DOCK_OUTPUT = "studio.view.output";
    public static final String DOCK_TERMINAL = "studio.view.terminal";
    public static final String DOCK_DEBUG_CONSOLE = "studio.view.debugConsole";
    public static final String DOCK_PERFORMANCE = "studio.view.performance";
    public static final String DOCK_BENCHMARKS = "studio.view.benchmarks";
    public static final String TOGGLE_COMPILER_EXPLORER = "studio.view.toggleCompilerExplorer";

    public static final String COMPILER_NEW_PROJECT = "studio.compiler.newProject";
    public static final String COMPILER_COMPILE = "studio.compiler.compile";
    public static final String COMPILER_RUN = "studio.compiler.run";
    public static final String COMPILER_COMPILE_AND_RUN = "studio.compiler.compileAndRun";
    public static final String COMPILER_STOP = "studio.compiler.stop";
    public static final String COMPILER_CLEAN = "studio.compiler.clean";
    public static final String COMPILER_REBUILD = "studio.compiler.rebuild";
    public static final String COMPILER_ACCELERATE = "studio.compiler.accelerate";
    public static final String COMPILER_OPTIMIZE = "studio.compiler.optimize";
    public static final String COMPILER_BENCHMARK = "studio.compiler.benchmark";
    public static final String COMPILER_TOOLCHAIN = "studio.compiler.toolchain";
    public static final String COMPILER_SETTINGS = "studio.compiler.settings";
    public static final String FOCUS_MODE = "studio.view.focusMode";
    public static final String FULL_SCREEN = "studio.view.fullScreen";
    public static final String TOGGLE_WORD_WRAP = "studio.view.wordWrap";
    public static final String ZOOM_IN = "studio.view.zoomIn";
    public static final String ZOOM_OUT = "studio.view.zoomOut";
    public static final String ZOOM_RESET = "studio.view.zoomReset";

    public static final String GO_TO_FILE = "studio.go.file";
    public static final String GO_TO_LINE = "studio.go.line";
    public static final String GO_TO_SYMBOL = "studio.go.symbol";
    public static final String NAVIGATE_BACK = "studio.go.navigateBack";
    public static final String NAVIGATE_FORWARD = "studio.go.navigateForward";
    public static final String SWITCH_DOCUMENT = "studio.go.switchDocument";
    public static final String CLOSE_POPUP = "studio.view.closePopup";

    public static final String EXPLORER_NEW_FILE = "studio.explorer.newFile";
    public static final String EXPLORER_NEW_FOLDER = "studio.explorer.newFolder";
    public static final String EXPLORER_RENAME = "studio.explorer.rename";
    public static final String EXPLORER_DELETE = "studio.explorer.delete";
    public static final String EXPLORER_COPY = "studio.explorer.copy";
    public static final String EXPLORER_CUT = "studio.explorer.cut";
    public static final String EXPLORER_PASTE = "studio.explorer.paste";
    public static final String EXPLORER_DUPLICATE = "studio.explorer.duplicate";
    public static final String EXPLORER_REFRESH = "studio.explorer.refresh";
    public static final String EXPLORER_REVEAL_ACTIVE = "studio.explorer.revealActive";
    public static final String EXPLORER_TOGGLE_HIDDEN = "studio.explorer.toggleHidden";

    public static final String EXTENSIONS_BROWSE = "studio.extensions.browse";
    public static final String EXTENSIONS_INSTALLED = "studio.extensions.installed";
    public static final String EXTENSIONS_RECOMMENDED = "studio.extensions.recommended";
    public static final String EXTENSIONS_UPDATES = "studio.extensions.updates";
    public static final String EXTENSIONS_INSTALL_VSIX = "studio.extensions.installVsix";
    public static final String EXTENSIONS_IMPORT_LOCAL = "studio.extensions.importLocal";
    public static final String EXTENSIONS_INSPECT_VSIX = "studio.extensions.inspectVsix";
    public static final String EXTENSIONS_ENABLED = "studio.extensions.enabled";
    public static final String EXTENSIONS_DISABLED = "studio.extensions.disabled";
    public static final String EXTENSIONS_REFRESH_INSTALLED = "studio.extensions.refreshInstalled";
    public static final String EXTENSIONS_MANAGE_THEMES = "studio.extensions.manageThemes";
    public static final String EXTENSIONS_DISCOVER = "studio.extensions.discover";
    public static final String EXTENSIONS_REFRESH = "studio.extensions.refresh";
    public static final String EXTENSIONS_IMPORT_INVENTORY = "studio.extensions.importInventory";
    public static final String EXTENSIONS_OPEN_DIRECTORY = "studio.extensions.openDirectory";
    public static final String EXTENSIONS_COMPATIBILITY = "studio.extensions.compatibility";
    public static final String EXTENSIONS_SETTINGS = "studio.extensions.settings";

    public static final String HELP_WELCOME = "studio.help.welcome";
    public static final String HELP_GETTING_STARTED = "studio.help.gettingStarted";
    public static final String HELP_KEYBOARD_SHORTCUTS = "studio.help.shortcuts";
    public static final String HELP_DOCUMENTATION = "studio.help.documentation";
    public static final String HELP_REPORT_ISSUE = "studio.help.reportIssue";
    public static final String HELP_ABOUT = "studio.help.about";

    private StudioCommands() {
    }
}
