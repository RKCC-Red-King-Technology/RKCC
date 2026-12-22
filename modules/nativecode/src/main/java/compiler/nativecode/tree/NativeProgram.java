package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

import java.util.ArrayList;
import java.util.List;

public final class NativeProgram {
    private final List<NativeStatement> statements;
    private final List<NativeFunction> functions;
    private final String divisionMessage;

    public NativeProgram(List<NativeStatement> statements) {
        this(statements, null, false);
    }

    public NativeProgram(List<NativeStatement> statements, String divisionMessage) {
        this(statements, divisionMessage, true);
    }

    private NativeProgram(List<NativeStatement> statements, String divisionMessage, boolean customMessage) {
        if (statements == null) {
            throw new IllegalArgumentException("Statements are required");
        }
        if (customMessage && divisionMessage == null) {
            throw new IllegalArgumentException("Division message is required");
        }
        this.statements = new ArrayList<NativeStatement>(statements);
        this.divisionMessage = divisionMessage;
        functions = new ArrayList<NativeFunction>();
        functions.add(new NativeFunction("main", List.of(), NativeType.INT, new BlockStatement(statements)));
    }

    public String getDivisionMessage() {
        return divisionMessage;
    }

    private NativeProgram(NativeFunction[] functions) {
        if (functions == null) {
            throw new IllegalArgumentException("Functions are required");
        }
        this.functions = new ArrayList<NativeFunction>(List.of(functions));
        statements = new ArrayList<NativeStatement>();
        divisionMessage = null;
    }

    public static NativeProgram withFunctions(List<NativeFunction> functions) {
        if (functions == null) {
            throw new IllegalArgumentException("Functions are required");
        }
        return new NativeProgram(functions.toArray(new NativeFunction[0]));
    }

    public List<NativeFunction> getFunctions() {
        return new ArrayList<NativeFunction>(functions);
    }

    public List<NativeStatement> getStatements() {
        return new ArrayList<NativeStatement>(statements);
    }
}
