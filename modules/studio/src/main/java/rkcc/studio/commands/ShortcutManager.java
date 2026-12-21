package rkcc.studio.commands;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Centralized keyboard shortcut definitions and single-path Scene dispatcher
 * (including Ctrl+K, S chord handling without duplicate event firing).
 */
public final class ShortcutManager {

    private final Map<String, KeyCombination> bindings = new LinkedHashMap<>();
    private final Map<KeyCombination, String> globalBindings = new LinkedHashMap<>();
    private final Map<KeyCombination, String> editorScopedBindings = new LinkedHashMap<>();

    private boolean chordKPending;
    private long chordKTimestampMs;

    public ShortcutManager() {
        registerDefaults();
    }

    private void registerDefaults() {
        bindGlobal(StudioCommands.NEW_FILE, new KeyCodeCombination(KeyCode.N, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.OPEN_FILE, new KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN));
        // bindGlobal(StudioCommands.OPEN_FOLDER, new KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.SAVE, new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.SAVE_AS, new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.CLOSE_EDITOR, new KeyCodeCombination(KeyCode.W, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.SWITCH_DOCUMENT, new KeyCodeCombination(KeyCode.TAB, KeyCombination.CONTROL_DOWN));
        bindGlobal(StudioCommands.TOGGLE_SIDEBAR, new KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.TOGGLE_DOCK, new KeyCodeCombination(KeyCode.J, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.COMMAND_PALETTE, new KeyCodeCombination(KeyCode.P, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.OPEN_EXTENSIONS, new KeyCodeCombination(KeyCode.X, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.FIND, new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.REPLACE, new KeyCodeCombination(KeyCode.H, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.FIND_IN_FILES, new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.REPLACE_IN_FILES, new KeyCodeCombination(KeyCode.H, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.GO_TO_FILE, new KeyCodeCombination(KeyCode.P, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.GO_TO_LINE, new KeyCodeCombination(KeyCode.G, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.GO_TO_SYMBOL, new KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));

        bindGlobal(StudioCommands.NAVIGATE_BACK, new KeyCodeCombination(KeyCode.LEFT, KeyCombination.ALT_DOWN));
        bindGlobal(StudioCommands.NAVIGATE_FORWARD, new KeyCodeCombination(KeyCode.RIGHT, KeyCombination.ALT_DOWN));

        bindGlobal(StudioCommands.ZOOM_IN, new KeyCodeCombination(KeyCode.EQUALS, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.ZOOM_OUT, new KeyCodeCombination(KeyCode.MINUS, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.ZOOM_RESET, new KeyCodeCombination(KeyCode.DIGIT0, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.SPLIT_EDITOR_HORIZONTAL, new KeyCodeCombination(KeyCode.BACK_SLASH, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.FULL_SCREEN, new KeyCodeCombination(KeyCode.F11));
        bindGlobal(StudioCommands.CLOSE_POPUP, new KeyCodeCombination(KeyCode.ESCAPE));
        bindGlobal(StudioCommands.COMPILER_COMPILE, new KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.COMPILER_COMPILE_AND_RUN, new KeyCodeCombination(KeyCode.F6));
        bindGlobal(StudioCommands.COMPILER_RUN, new KeyCodeCombination(KeyCode.U, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.COMPILER_STOP, new KeyCodeCombination(KeyCode.F6, KeyCombination.SHIFT_DOWN));
        bindGlobal(StudioCommands.COMPILER_BENCHMARK, new KeyCodeCombination(KeyCode.F9, KeyCombination.SHORTCUT_DOWN));
        bindGlobal(StudioCommands.TOGGLE_COMPILER_EXPLORER, new KeyCodeCombination(KeyCode.E, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));

        // Scoped to editor surface so text fields (Find, Command Palette, Go To Line) retain native Cut/Copy/Paste/Undo
        bindEditor(StudioCommands.UNDO, new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.REDO, new KeyCodeCombination(KeyCode.Y, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.REDO_ALT, new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindEditor(StudioCommands.CUT, new KeyCodeCombination(KeyCode.X, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.COPY, new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.PASTE, new KeyCodeCombination(KeyCode.V, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.SELECT_ALL, new KeyCodeCombination(KeyCode.A, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.TOGGLE_LINE_COMMENT, new KeyCodeCombination(KeyCode.SLASH, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.TOGGLE_BLOCK_COMMENT, new KeyCodeCombination(KeyCode.SLASH, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindEditor(StudioCommands.DUPLICATE_LINE, new KeyCodeCombination(KeyCode.D, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindEditor(StudioCommands.MOVE_LINE_UP, new KeyCodeCombination(KeyCode.UP, KeyCombination.ALT_DOWN));
        bindEditor(StudioCommands.MOVE_LINE_DOWN, new KeyCodeCombination(KeyCode.DOWN, KeyCombination.ALT_DOWN));
        bindEditor(StudioCommands.DELETE_LINE, new KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindEditor(StudioCommands.INSERT_LINE_ABOVE, new KeyCodeCombination(KeyCode.ENTER, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindEditor(StudioCommands.INSERT_LINE_BELOW, new KeyCodeCombination(KeyCode.ENTER, KeyCombination.SHORTCUT_DOWN));
        bindEditor(StudioCommands.JUMP_TO_BRACKET, new KeyCodeCombination(KeyCode.BACK_SLASH, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));
        bindEditor(StudioCommands.INSERT_SNIPPET, new KeyCodeCombination(KeyCode.SPACE, KeyCombination.SHORTCUT_DOWN));
    }

    private final Map<KeyCombination, String> explorerScopedBindings = new LinkedHashMap<>();

    {
        explorerScopedBindings.put(new KeyCodeCombination(KeyCode.F2), StudioCommands.EXPLORER_RENAME);
        explorerScopedBindings.put(new KeyCodeCombination(KeyCode.DELETE), StudioCommands.EXPLORER_DELETE);
        explorerScopedBindings.put(new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN), StudioCommands.EXPLORER_COPY);
        explorerScopedBindings.put(new KeyCodeCombination(KeyCode.X, KeyCombination.SHORTCUT_DOWN), StudioCommands.EXPLORER_CUT);
        explorerScopedBindings.put(new KeyCodeCombination(KeyCode.V, KeyCombination.SHORTCUT_DOWN), StudioCommands.EXPLORER_PASTE);
        explorerScopedBindings.put(new KeyCodeCombination(KeyCode.F5), StudioCommands.EXPLORER_REFRESH);
    }

    private void bindGlobal(String commandId, KeyCombination combination) {
        bindings.put(commandId, combination);
        globalBindings.put(combination, commandId);
    }

    private void bindEditor(String commandId, KeyCombination combination) {
        bindings.put(commandId, combination);
        editorScopedBindings.put(combination, commandId);
    }

    public Optional<KeyCombination> bindingFor(String commandId) {
        return Optional.ofNullable(bindings.get(commandId));
    }

    public String displayTextFor(String commandId) {
        if (StudioCommands.SAVE_ALL.equals(commandId)) {
            return "Ctrl+K, S";
        }
        return bindingFor(commandId).map(KeyCombination::getDisplayText).orElse("");
    }

    public Map<String, KeyCombination> allBindings() {
        return Collections.unmodifiableMap(bindings);
    }

    /**
     * Installs a single centralized KeyEvent filter to dispatch chords, global shortcuts,
     * and editor shortcuts cleanly without double-execution.
     */
    public void attachToScene(
        Scene scene,
        CommandRegistry registry,
        BooleanSupplier isEditorFocused,
        BooleanSupplier isExplorerFocused,
        Runnable onChordArmed,
        Runnable onChordCleared
    ) {
        Objects.requireNonNull(scene, "scene must not be null");
        Objects.requireNonNull(registry, "registry must not be null");

        KeyCombination chordLead = new KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (chordKPending) {
                boolean withinWindow = (System.currentTimeMillis() - chordKTimestampMs) <= 2500L;
                chordKPending = false;
                if (onChordCleared != null) {
                    onChordCleared.run();
                }
                if (withinWindow && !event.isAltDown()) {
                    if (event.getCode() == KeyCode.S) {
                        registry.execute(StudioCommands.SAVE_ALL);
                        event.consume();
                        return;
                    }
                    if (event.getCode() == KeyCode.O) {
                        registry.execute(StudioCommands.OPEN_FOLDER);
                        event.consume();
                        return;
                    }
                }
            }

            if (chordLead.match(event)) {
                chordKPending = true;
                chordKTimestampMs = System.currentTimeMillis();
                if (onChordArmed != null) {
                    onChordArmed.run();
                }
                event.consume();
                return;
            }

            Node focusOwner = scene.getFocusOwner();
            boolean inSmallInput = focusOwner instanceof TextInputControl;

            if (!inSmallInput && isExplorerFocused != null && isExplorerFocused.getAsBoolean()) {
                for (var entry : explorerScopedBindings.entrySet()) {
                    if (entry.getKey().match(event)) {
                        if (registry.execute(entry.getValue())) {
                            event.consume();
                            return;
                        }
                    }
                }
            }

            if (!inSmallInput && isEditorFocused.getAsBoolean()) {
                for (var entry : editorScopedBindings.entrySet()) {
                    if (entry.getKey().match(event)) {
                        String cmdId = entry.getValue().equals(StudioCommands.REDO_ALT)
                            ? StudioCommands.REDO
                            : entry.getValue();
                        registry.execute(cmdId);
                        event.consume();
                        return;
                    }
                }
            }

            for (var entry : globalBindings.entrySet()) {
                if (entry.getKey().match(event)) {
                    String cmdId = entry.getValue();
                    if (StudioCommands.CLOSE_POPUP.equals(cmdId)) {
                        if (registry.execute(cmdId)) {
                            event.consume();
                        }
                        return;
                    }
                    registry.execute(cmdId);
                    event.consume();
                    return;
                }
            }
        });
    }
}
