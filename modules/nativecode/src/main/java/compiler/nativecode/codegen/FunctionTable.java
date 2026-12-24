package compiler.nativecode.codegen;

import compiler.nativecode.NativeType;
import compiler.nativecode.tree.NativeFunction;

import java.util.ArrayList;
import java.util.List;

final class FunctionTable {
    private final List<NativeFunction> functions = new ArrayList<NativeFunction>();
    private final List<String> labels = new ArrayList<String>();

    FunctionTable(List<NativeFunction> entries, AssemblyWriter code) {
        for (NativeFunction function : entries) {
            if (function == null) {
                throw new IllegalArgumentException("Function is required");
            }
            for (NativeFunction existing : functions) {
                if (existing.getName().equals(function.getName())) {
                    throw new IllegalArgumentException("Duplicate function: " + function.getName());
                }
            }
            functions.add(function);
            labels.add(function.getName().equals("main") ? "main" : code.newLabel("function"));
        }
        NativeFunction main = get("main");
        if (!main.getParameters().isEmpty() || main.getReturnType() != NativeType.INT) {
            throw new IllegalArgumentException("main must take no parameters and return int");
        }
    }

    NativeFunction get(String name) {
        for (NativeFunction function : functions) {
            if (function.getName().equals(name)) return function;
        }
        throw new IllegalArgumentException("Unknown function: " + name);
    }

    String label(String name) {
        for (int i = 0; i < functions.size(); i++) {
            if (functions.get(i).getName().equals(name)) return labels.get(i);
        }
        throw new IllegalArgumentException("Unknown function: " + name);
    }
}