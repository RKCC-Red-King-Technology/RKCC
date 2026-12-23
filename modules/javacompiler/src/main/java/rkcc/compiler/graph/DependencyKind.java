package rkcc.compiler.graph;

/**
 * Classification of data dependencies between TAC instructions.
 */
public enum DependencyKind {
    /** Read-After-Write (true flow dependency). */
    RAW,
    /** Write-After-Read (anti-dependency). */
    WAR,
    /** Write-After-Write (output dependency). */
    WAW
}
