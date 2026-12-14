package rkcc.compiler.semantic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Nested lexical scopes with outward lookup. {@link #declare(Symbol)} only
 * rejects same-scope duplicates; {@link #declareLocal(Symbol)} applies Java's
 * stricter local-variable rule (no shadowing of an enclosing local).
 */
public final class SymbolTable {
    private final Deque<LinkedHashMap<String, Symbol>> scopes = new ArrayDeque<>();

    public SymbolTable() { enterScope(); }

    public void enterScope() { scopes.push(new LinkedHashMap<>()); }

    public void exitScope() {
        if (scopes.size() <= 1) throw new IllegalStateException("Cannot exit the global scope");
        scopes.pop();
    }

    public int scopeDepth() { return scopes.size() - 1; }

    public boolean declare(String name, TypeDescriptor type, SourceLocation location, boolean isFinal) {
        return declare(new Symbol(name, type, scopeDepth(), location, isFinal));
    }

    public boolean declare(Symbol symbol) {
        if (symbol == null) throw new IllegalArgumentException("symbol must not be null");
        Map<String, Symbol> current = scopes.peek();
        if (current.containsKey(symbol.name())) return false;
        current.put(symbol.name(), symbol);
        return true;
    }

    /**
     * Declares a Java local variable. Unlike {@link #declare(Symbol)}, this
     * rejects a name that is already visible from ANY enclosing scope, because
     * Java forbids a local variable from shadowing another local variable
     * (JLS 6.4). Returns {@code false} when the declaration is rejected.
     */
    public boolean declareLocal(Symbol symbol) {
        if (symbol == null) throw new IllegalArgumentException("symbol must not be null");
        if (resolve(symbol.name()).isPresent()) return false;
        return declare(symbol);
    }

    public Optional<Symbol> resolve(String name) {
        if (name == null) return Optional.empty();
        for (Map<String, Symbol> scope : scopes) {
            Symbol found = scope.get(name);
            if (found != null) return Optional.of(found);
        }
        return Optional.empty();
    }

    public Optional<Symbol> resolveInCurrentScope(String name) {
        return Optional.ofNullable(scopes.peek().get(name));
    }

    public void replaceCurrent(Symbol symbol) {
        if (symbol == null) throw new IllegalArgumentException("symbol must not be null");
        if (!scopes.peek().containsKey(symbol.name())) {
            throw new IllegalStateException("No current-scope declaration for " + symbol.name());
        }
        scopes.peek().put(symbol.name(), symbol);
    }

    /** Visible symbols, with inner-scope declarations shadowing outer declarations. */
    public Map<String, Symbol> snapshotVisible() {
        LinkedHashMap<String, Symbol> visible = new LinkedHashMap<>();
        List<Map<String, Symbol>> ordered = new ArrayList<>(scopes);
        Collections.reverse(ordered);
        for (Map<String, Symbol> scope : ordered) visible.putAll(scope);
        return Collections.unmodifiableMap(visible);
    }

    public int scopeCount() { return scopes.size(); }
}
