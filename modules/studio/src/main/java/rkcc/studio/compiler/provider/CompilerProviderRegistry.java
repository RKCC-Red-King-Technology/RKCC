package rkcc.studio.compiler.provider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Ordered thread-safe registry of {@link CompilerProvider} implementations.
 */
public final class CompilerProviderRegistry {

    private final Map<String, CompilerProvider> providers = new LinkedHashMap<>();

    public synchronized void register(CompilerProvider provider) {
        Objects.requireNonNull(provider, "provider must not be null");
        providers.put(provider.id().trim().toLowerCase(Locale.ROOT), provider);
    }

    public synchronized Optional<CompilerProvider> find(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(providers.get(id.trim().toLowerCase(Locale.ROOT)));
    }

    public synchronized List<CompilerProvider> all() {
        return List.copyOf(new ArrayList<>(providers.values()));
    }

    public static CompilerProviderRegistry createDefault() {
        CompilerProviderRegistry reg = new CompilerProviderRegistry();
        reg.register(new RkccJavaCompilerProvider());
        reg.register(new RkccBooleanProvider());
        reg.register(new StandardJavaProvider());
        return reg;
    }
}
