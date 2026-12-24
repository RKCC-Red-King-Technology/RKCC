package compiler.nativecode.codegen;

import compiler.nativecode.NativeType;

import java.util.ArrayList;
import java.util.List;

final class LocalVariableTable {
    static final class Local {
        private final String name;
        private final NativeType type;
        private final int offset;
        private boolean initialized;

        Local(String name, NativeType type, int offset) {
            this.name = name;
            this.type = type;
            this.offset = offset;
        }

        String getName() {
            return name;
        }
        NativeType getType() {
            return type;
        }
        int getOffset() {
            return offset;
        }
        boolean isInitialized() {
            return initialized;
        }
        void markInitialized() {
            initialized = true;
        }
    }

    private final List<Local> locals = new ArrayList<Local>();
    private final List<Integer> scopes = new ArrayList<Integer>();

    void enterScope() {
        scopes.add(locals.size());
    }

    void leaveScope() {
        int size = scopes.remove(scopes.size() - 1);
        while (locals.size() > size) locals.remove(locals.size() - 1);
    }

    Local declare(String name, NativeType type) {
        if (find(name) != null) {
            throw new IllegalArgumentException("Duplicate variable: " + name);
        }
        Local local = new Local(name, type, (locals.size() + 1) * 8);
        locals.add(local);
        return local;
    }

    Local get(String name) {
        Local local = find(name);
        if (local == null) {
            throw new IllegalArgumentException("Unknown variable: " + name);
        }
        return local;
    }

    List<Boolean> initialization() {
        List<Boolean> state = new ArrayList<Boolean>();
        for (Local local : locals) state.add(local.initialized);
        return state;
    }

    void restore(List<Boolean> state) {
        for (int i = 0; i < state.size(); i++) locals.get(i).initialized = state.get(i);
    }

    void merge(List<Boolean> first, List<Boolean> second) {
        for (int i = 0; i < first.size(); i++) {
            locals.get(i).initialized = first.get(i) && second.get(i);
        }
    }

    private Local find(String name) {
        for (Local local : locals) {
            if (local.name.equals(name)) return local;
        }
        return null;
    }
}
