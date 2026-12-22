package compiler.nativecode.tree;

import java.util.ArrayList;
import java.util.List;

public final class BlockStatement extends NativeStatement {
    private final List<NativeStatement> statements;

    public BlockStatement(List<NativeStatement> statements) {
        if (statements == null) {
            throw new IllegalArgumentException("Statements are required");
        }
        this.statements = new ArrayList<NativeStatement>(statements);
    }

    public List<NativeStatement> getStatements() {
        return new ArrayList<NativeStatement>(statements);
    }
}