package rkcc.studio.language;

import java.io.Closeable;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Background syntax tokenization service with monotonic version cancellation so stale results
 * never overwrite newer document edits.
 */
public final class HighlightingService implements Closeable {

    public record HighlightResult(long version, String languageId, List<SyntaxTokenSpan> spans) {
    }

    private final ExecutorService workerPool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "rkcc-syntax-highlighter");
        t.setDaemon(true);
        return t;
    });

    public List<SyntaxTokenSpan> highlightSynchronous(LanguageDefinition language, String text) {
        Objects.requireNonNull(language, "language must not be null");
        return language.tokenizer().tokenize(text != null ? text : "");
    }

    public CompletableFuture<HighlightResult> highlightAsync(
        LanguageDefinition language,
        String text,
        long version,
        AtomicLong latestVersion
    ) {
        Objects.requireNonNull(language, "language must not be null");
        String snapshot = text != null ? text : "";
        return CompletableFuture.supplyAsync(() -> {
            if (latestVersion != null && latestVersion.get() != version) {
                return new HighlightResult(version, language.id(), List.of());
            }
            List<SyntaxTokenSpan> spans = language.tokenizer().tokenize(snapshot);
            if (latestVersion != null && latestVersion.get() != version) {
                return new HighlightResult(version, language.id(), List.of());
            }
            return new HighlightResult(version, language.id(), spans);
        }, workerPool);
    }

    @Override
    public void close() {
        workerPool.shutdownNow();
    }
}
