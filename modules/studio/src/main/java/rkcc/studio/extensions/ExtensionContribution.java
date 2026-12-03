package rkcc.studio.extensions;

import java.util.List;
import java.util.Map;

/**
 * Typed extension contribution descriptor and future compiler-centric integration contracts.
 * Declarations captured during Milestone 05 remain metadata-only until Milestone 06 import or
 * explicit host activation is implemented.
 */
public record ExtensionContribution(
    String contributionPoint,
    Kind kind,
    int itemCount,
    List<String> summaryItems
) {

    public enum Kind {
        THEME,
        COLOR_DEFINITION,
        ICON_THEME,
        PRODUCT_ICON_THEME,
        FILE_ASSOCIATION,
        LANGUAGE_CONFIGURATION,
        SYNTAX_GRAMMAR,
        SNIPPET,
        COMMAND,
        KEYBINDING,
        SETTING,
        DEBUGGER,
        VIEW,
        VIEW_CONTAINER,
        MENU,
        TASK_DEFINITION,
        COMPILER_TOOL,
        OTHER
    }

    public ExtensionContribution {
        contributionPoint = contributionPoint == null ? "" : contributionPoint;
        kind = kind == null ? Kind.OTHER : kind;
        summaryItems = summaryItems == null ? List.of() : List.copyOf(summaryItems);
    }

    public static Kind classifyPoint(String point) {
        if (point == null) {
            return Kind.OTHER;
        }
        return switch (point) {
            case "themes" -> Kind.THEME;
            case "colors" -> Kind.COLOR_DEFINITION;
            case "iconThemes" -> Kind.ICON_THEME;
            case "productIconThemes" -> Kind.PRODUCT_ICON_THEME;
            case "languages" -> Kind.LANGUAGE_CONFIGURATION;
            case "grammars" -> Kind.SYNTAX_GRAMMAR;
            case "snippets" -> Kind.SNIPPET;
            case "commands" -> Kind.COMMAND;
            case "keybindings" -> Kind.KEYBINDING;
            case "configuration", "configurationDefaults" -> Kind.SETTING;
            case "debuggers" -> Kind.DEBUGGER;
            case "views" -> Kind.VIEW;
            case "viewsContainers" -> Kind.VIEW_CONTAINER;
            case "menus", "submenus" -> Kind.MENU;
            case "taskDefinitions" -> Kind.TASK_DEFINITION;
            default -> Kind.OTHER;
        };
    }

    /**
     * Future contribution registrar interface designed for declarative resource importers (Milestone 06)
     * and compiler-centric visualizations (tokens, AST, IR, MLIR/LLVM passes, x86 registers/memory).
     */
    public interface ContributionImporter {
        Kind supportedKind();

        boolean supportsImportInCurrentMilestone();

        String targetRegistryName();
    }

    /**
     * Descriptor contract allowing future compiler visualization tools (AST, IR, LLVM/MLIR, x86,
     * JavaCompiler diagnostics) to register panels, commands, and pipeline stages safely.
     */
    public record CompilerExtensionHookDescriptor(
        String toolId,
        String stageName,
        String displayTitle,
        List<String> supportedLanguages,
        Map<String, String> metadata
    ) {
        public CompilerExtensionHookDescriptor {
            toolId = toolId == null ? "" : toolId;
            stageName = stageName == null ? "" : stageName;
            displayTitle = displayTitle == null ? "" : displayTitle;
            supportedLanguages = supportedLanguages == null ? List.of() : List.copyOf(supportedLanguages);
            metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }
    }
}
