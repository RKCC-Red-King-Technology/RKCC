package rkcc.studio.extensions;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pluggable extension discovery source model spanning VS Code local installations, user VSIX/directories,
 * imported inventories, and future open registries, Neovim plugins, or compiler visualization modules.
 */
public final class ExtensionSource {

    public enum Kind {
        VSCODE_CLI("VS Code CLI"),
        VSCODE_DEFAULT_DIR("VS Code Local Extensions"),
        VSCODE_INSIDERS_DIR("VS Code Insiders"),
        USER_EXTENSIONS_DIR("User Directory"),
        VSIX_PACKAGE("VSIX Package"),
        IMPORTED_INVENTORY("Imported Inventory"),
        OPEN_VSX_FUTURE("Open VSX (Planned)"),
        NEOVIM_PLUGIN_FUTURE("Neovim Plugin (Planned)"),
        COMPILER_TOOL_FUTURE("Compiler Tooling (Planned)");

        private final String displayLabel;

        Kind(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }

        public static Kind parseOrDefault(String raw, Kind fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
    }

    /**
     * Metadata describing one source queried during discovery.
     */
    public record DiscoverySourceInfo(
        String sourceId,
        Kind sourceType,
        String location,
        boolean available,
        int discoveredCount,
        String notes
    ) {
        public DiscoverySourceInfo {
            sourceId = sourceId == null ? "" : sourceId;
            sourceType = Objects.requireNonNullElse(sourceType, Kind.USER_EXTENSIONS_DIR);
            location = location == null ? "" : location;
            notes = notes == null ? "" : notes;
        }
    }

    /**
     * Pluggable discovery source contract for future local, Open VSX, Neovim, or compiler plugin sources.
     */
    public interface ExtensionSourceProvider {
        Kind sourceKind();

        String sourceName();

        boolean isAvailable();

        List<ExtensionDescriptor> discover();
    }

    private ExtensionSource() {
    }
}
