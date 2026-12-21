package rkcc.studio.ui.editor;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;
import rkcc.studio.editor.SearchEngine;
import rkcc.studio.language.BracketMatcher;
import rkcc.studio.language.SyntaxTokenSpan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Combines base lexical syntax token spans with layered bracket highlights, bracket depth
 * colorization, trailing whitespace markers, and active find/replace match overlays.
 */
public final class StyleSpanMerger {

    private record EventPoint(int offset, String styleClass, boolean add) {
    }

    private StyleSpanMerger() {
    }

    public static StyleSpans<Collection<String>> buildMergedSpans(
        int textLength,
        String text,
        List<SyntaxTokenSpan> syntaxSpans,
        BracketMatcher.MatchResult bracketMatch,
        List<BracketMatcher.ColoredBracket> bracketColors,
        boolean highlightTrailingWhitespace,
        List<SearchEngine.SearchMatch> searchMatches,
        int activeSearchIndex
    ) {
        return buildMergedSpans(
            textLength,
            text,
            syntaxSpans,
            bracketMatch,
            bracketColors,
            highlightTrailingWhitespace,
            searchMatches,
            activeSearchIndex,
            List.of()
        );
    }

    public static StyleSpans<Collection<String>> buildMergedSpans(
        int textLength,
        String text,
        List<SyntaxTokenSpan> syntaxSpans,
        BracketMatcher.MatchResult bracketMatch,
        List<BracketMatcher.ColoredBracket> bracketColors,
        boolean highlightTrailingWhitespace,
        List<SearchEngine.SearchMatch> searchMatches,
        int activeSearchIndex,
        List<DiagnosticMarkerHelper.DiagnosticMarker> diagnosticMarkers
    ) {
        StyleSpansBuilder<Collection<String>> builder = new StyleSpansBuilder<>();
        if (textLength <= 0) {
            builder.add(Collections.emptyList(), 0);
            return builder.create();
        }

        List<EventPoint> events = new ArrayList<>();
        if (syntaxSpans != null) {
            for (SyntaxTokenSpan span : syntaxSpans) {
                int s = clamp(span.start(), textLength);
                int e = clamp(span.end(), textLength);
                if (e > s) {
                    events.add(new EventPoint(s, span.token().styleClass(), true));
                    events.add(new EventPoint(e, span.token().styleClass(), false));
                }
            }
        }

        if (bracketColors != null) {
            for (BracketMatcher.ColoredBracket cb : bracketColors) {
                if (cb.offset() >= 0 && cb.offset() < textLength) {
                    String cls = "bracket-depth-" + Math.max(0, cb.depth() % 4);
                    events.add(new EventPoint(cb.offset(), cls, true));
                    events.add(new EventPoint(cb.offset() + 1, cls, false));
                }
            }
        }

        if (bracketMatch != null) {
            if (bracketMatch.matched()) {
                addSingleCharClass(events, bracketMatch.primaryOffset(), "bracket-match", textLength);
                addSingleCharClass(events, bracketMatch.partnerOffset(), "bracket-match", textLength);
            } else if (bracketMatch.unmatchedOffset() >= 0) {
                addSingleCharClass(events, bracketMatch.unmatchedOffset(), "bracket-unmatched", textLength);
            }
        }

        if (highlightTrailingWhitespace && text != null) {
            int lineStart = 0;
            while (lineStart <= textLength) {
                int nl = text.indexOf('\n', lineStart);
                int lineEnd = nl < 0 ? textLength : nl;
                int wsStart = lineEnd;
                while (wsStart > lineStart && (text.charAt(wsStart - 1) == ' ' || text.charAt(wsStart - 1) == '\t')) {
                    wsStart--;
                }
                if (wsStart < lineEnd) {
                    events.add(new EventPoint(wsStart, "ws-trailing", true));
                    events.add(new EventPoint(lineEnd, "ws-trailing", false));
                }
                if (nl < 0) {
                    break;
                }
                lineStart = nl + 1;
            }
        }

        if (searchMatches != null) {
            for (int i = 0; i < searchMatches.size(); i++) {
                SearchEngine.SearchMatch m = searchMatches.get(i);
                int s = clamp(m.start(), textLength);
                int e = clamp(m.end(), textLength);
                if (e > s) {
                    String cls = (i == activeSearchIndex) ? "search-match-active" : "search-match";
                    events.add(new EventPoint(s, cls, true));
                    events.add(new EventPoint(e, cls, false));
                }
            }
        }

        if (diagnosticMarkers != null) {
            for (DiagnosticMarkerHelper.DiagnosticMarker marker : diagnosticMarkers) {
                int s = clamp(marker.startOffset(), textLength);
                int e = clamp(marker.endOffset(), textLength);
                if (e > s) {
                    String cls = DiagnosticMarkerHelper.styleClassFor(marker.severity());
                    events.add(new EventPoint(s, cls, true));
                    events.add(new EventPoint(e, cls, false));
                }
            }
        }

        if (events.isEmpty()) {
            builder.add(Collections.emptyList(), textLength);
            return builder.create();
        }

        events.sort(Comparator.comparingInt(EventPoint::offset));

        Set<String> activeClasses = new LinkedHashSet<>();
        int cursor = 0;
        int idx = 0;
        while (idx < events.size()) {
            int pos = events.get(idx).offset();
            if (pos > cursor) {
                builder.add(List.copyOf(activeClasses), pos - cursor);
                cursor = pos;
            }
            while (idx < events.size() && events.get(idx).offset() == pos) {
                EventPoint ep = events.get(idx);
                if (ep.add()) {
                    activeClasses.add(ep.styleClass());
                } else {
                    activeClasses.remove(ep.styleClass());
                }
                idx++;
            }
        }
        if (cursor < textLength) {
            builder.add(Collections.emptyList(), textLength - cursor);
        }
        return builder.create();
    }

    private static void addSingleCharClass(List<EventPoint> events, int offset, String cls, int maxLen) {
        if (offset >= 0 && offset < maxLen) {
            events.add(new EventPoint(offset, cls, true));
            events.add(new EventPoint(offset + 1, cls, false));
        }
    }

    private static int clamp(int offset, int max) {
        return Math.max(0, Math.min(offset, max));
    }
}
