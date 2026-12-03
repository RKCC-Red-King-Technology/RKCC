package rkcc.studio.language;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LanguageAndSyntaxTest {

    @Test
    void detectsAllSupportedLanguagesByExtensionFilenameShebangAndFallback() {
        LanguageRegistry registry = new LanguageRegistry();
        LanguageDetector detector = new LanguageDetector(registry);

        assertEquals("java", detector.detect(Path.of("Main.java"), "", null).id());
        assertEquals("python", detector.detect(Path.of("example.py"), "", null).id());
        assertEquals("c", detector.detect(Path.of("program.c"), "", null).id());
        assertEquals("cpp", detector.detect(Path.of("program.cpp"), "", null).id());
        assertEquals("javascript", detector.detect(Path.of("app.js"), "", null).id());
        assertEquals("typescript", detector.detect(Path.of("types.ts"), "", null).id());
        assertEquals("html", detector.detect(Path.of("index.html"), "", null).id());
        assertEquals("css", detector.detect(Path.of("styles.css"), "", null).id());
        assertEquals("json", detector.detect(Path.of("config.json"), "", null).id());
        assertEquals("xml", detector.detect(Path.of("pom.xml"), "", null).id());
        assertEquals("markdown", detector.detect(Path.of("README.md"), "", null).id());
        assertEquals("sql", detector.detect(Path.of("queries.sql"), "", null).id());
        assertEquals("bash", detector.detect(Path.of("deploy.sh"), "", null).id());
        assertEquals("powershell", detector.detect(Path.of("build.ps1"), "", null).id());
        assertEquals("yaml", detector.detect(Path.of("ci.yml"), "", null).id());
        assertEquals("properties", detector.detect(Path.of("app.properties"), "", null).id());
        assertEquals("plaintext", detector.detect(Path.of("notes.unknown"), "", null).id());

        // Shebang detection & manual override
        assertEquals("python", detector.detect(Path.of("script_no_ext"), "#!/usr/bin/env python3\nprint(1)", null).id());
        assertEquals("bash", detector.detect(Path.of("runner"), "#!/bin/bash\necho hi", null).id());
        assertEquals("sql", detector.detect(Path.of("Main.java"), "public class Main {}", "sql").id());
    }

    @Test
    void supportsExtensibleLanguageRegistrationWithoutCoreChanges() {
        LanguageRegistry registry = new LanguageRegistry();
        LanguageDefinition custom = new LanguageDefinition(
            "rkcc", "RKCC IR", java.util.Set.of("rkcc"), java.util.Set.of(), java.util.Set.of(),
            java.util.Set.of("emit", "ret"), java.util.Set.of("i32"), java.util.Set.of("true"),
            CommentConfiguration.C_STYLE, BracketConfiguration.STANDARD_CODE, LanguageConfiguration.BRACE_CODE,
            LexicalHighlighters.codeScanner(
                java.util.Set.of("emit", "ret"), java.util.Set.of("i32"), java.util.Set.of("true"),
                CommentConfiguration.C_STYLE, LanguageConfiguration.BRACE_CODE, false, false)
        );
        registry.registerLanguage(custom);
        LanguageDetector detector = new LanguageDetector(registry);
        assertEquals("rkcc", detector.detect(Path.of("kernel.rkcc"), "emit i32", null).id());
    }

    @Test
    void tokenizesStringsCommentsEscapesAndRejectsFalseKeywordsInsideCommentsOrStrings() {
        LanguageRegistry registry = new LanguageRegistry();
        LanguageDefinition java = registry.getOrPlainText("java");
        String code = """
            @Override
            public class Demo {
                // class return if while should stay COMMENT
                /* multiline comment with "fake" int */
                String msg = "class \\"hello\\"\\n";
                int count = 42;
                boolean ok = true;
            }
            """;

        List<SyntaxTokenSpan> spans = java.tokenizer().tokenize(code);
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.ANNOTATION));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.KEYWORD));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.CLASS_NAME));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.COMMENT));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.STRING));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.ESCAPE));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.NUMBER));
        assertTrue(spans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.BOOLEAN));

        int commentLineStart = code.indexOf("// class");
        int commentLineEnd = code.indexOf('\n', commentLineStart);
        boolean falseKeywordInComment = spans.stream()
            .anyMatch(s -> s.start() >= commentLineStart && s.end() <= commentLineEnd && s.token() == SyntaxStyleToken.KEYWORD);
        assertFalse(falseKeywordInComment, "Keywords inside comments must never be highlighted as KEYWORD");

        int stringStart = code.indexOf("\"class");
        int stringEnd = code.indexOf(";\n", stringStart);
        boolean falseKeywordInString = spans.stream()
            .anyMatch(s -> s.start() >= stringStart && s.end() <= stringEnd && s.token() == SyntaxStyleToken.KEYWORD);
        assertFalse(falseKeywordInString, "Keywords inside strings must never be highlighted as KEYWORD");
    }

    @Test
    void tokenizesStructuredAndIncompleteMalformedCodeWithoutFailure() throws Exception {
        LanguageRegistry registry = new LanguageRegistry();

        var jsonSpans = registry.getOrPlainText("json").tokenizer().tokenize("{\"name\": \"RKCC\", \"ver\": 4, \"ok\": true}");
        assertTrue(jsonSpans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.JSON_KEY));
        assertTrue(jsonSpans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.NUMBER));

        var htmlSpans = registry.getOrPlainText("html").tokenizer().tokenize("<div class=\"box\"><!-- note --></div>");
        assertTrue(htmlSpans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.TAG));
        assertTrue(htmlSpans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.ATTRIBUTE));
        assertTrue(htmlSpans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.COMMENT));

        var mdSpans = registry.getOrPlainText("markdown").tokenizer().tokenize("# Title\n[RKCC](https://example.org)\n`code`");
        assertTrue(mdSpans.stream().anyMatch(s -> s.token() == SyntaxStyleToken.HEADING));

        // Unclosed incomplete code while typing
        var broken = registry.getOrPlainText("python").tokenizer().tokenize("def foo():\n    s = \"unclosed\n    '''still typing");
        assertFalse(broken.isEmpty());

        // HighlightingService stale version cancellation
        try (HighlightingService service = new HighlightingService()) {
            AtomicLong version = new AtomicLong(2L);
            var stale = service.highlightAsync(registry.getOrPlainText("java"), "class A {}", 1L, version).get();
            assertTrue(stale.spans().isEmpty());
        }
    }
}
