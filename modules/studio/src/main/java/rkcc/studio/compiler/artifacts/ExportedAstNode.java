package rkcc.studio.compiler.artifacts;

import java.util.List;

/**
 * Immutable AST tree node parsed directly from backend compiler exports for read-only inspection.
 */
public record ExportedAstNode(
    String nodeKind,
    String value,
    String resolvedType,
    String constantValue,
    int line,
    int column,
    List<ExportedAstNode> children
) {

    public ExportedAstNode {
        nodeKind = (nodeKind == null || nodeKind.isBlank()) ? "Node" : nodeKind;
        value = value == null ? "" : value;
        resolvedType = resolvedType == null ? "" : resolvedType;
        constantValue = constantValue == null ? "" : constantValue;
        children = children == null ? List.of() : List.copyOf(children);
    }

    public String displayLabel() {
        StringBuilder sb = new StringBuilder(nodeKind);
        if (!value.isEmpty()) {
            sb.append(" (").append(value).append(")");
        }
        if (!resolvedType.isEmpty()) {
            sb.append(" : ").append(resolvedType);
        }
        if (!constantValue.isEmpty()) {
            sb.append(" [const=").append(constantValue).append("]");
        }
        if (line > 0) {
            sb.append(" @ ").append(line).append(column > 0 ? ":" + column : "");
        }
        return sb.toString();
    }
}
