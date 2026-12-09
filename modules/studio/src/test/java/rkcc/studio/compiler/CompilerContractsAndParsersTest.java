package rkcc.studio.compiler;

import org.junit.jupiter.api.Test;
import rkcc.studio.compiler.artifacts.ArtifactType;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.CompilerCapabilityContractParser;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.diagnostics.CompilerContractResultParser;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CompilerContractsAndParsersTest {

    @Test
    void parsesValidSchemaV1CapabilitiesAndDefaultsMissingFlagsToDisabled() throws IOException {
        String json = """
            {
              "schemaVersion": 1,
              "compilerName": "RKCC Java Compiler",
              "compilerVersion": "0.9.0",
              "supportedTargets": ["linux-x86_64", "unknown-experimental"],
              "supportedLanguageFeatures": ["int", "boolean", "casts"],
              "capabilities": {
                "sourceCompilation": true,
                "tokenExport": true,
                "astExport": true,
                "assemblyGeneration": true,
                "structuredDiagnostics": true,
                "acceleration": {
                  "supported": true,
                  "caching": true,
                  "incrementalCompilation": false,
                  "parallelCompilation": true,
                  "stageProfiling": true,
                  "flags": {
                    "cache": "--cache",
                    "parallel": "--jobs"
                  }
                },
                "optimization": {
                  "supported": true,
                  "levels": ["NONE", "STANDARD", "AGGRESSIVE"],
                  "levelFlags": { "STANDARD": "-O2" },
                  "passes": [
                    {"id": "dce", "name": "Dead Code Elimination", "description": "Eliminates unreachable code", "defaultEnabled": true}
                  ],
                  "passSelectionSupported": true,
                  "optimizationReportSupported": true
                }
              }
            }
            """;

        CompilerCapabilities caps = CompilerCapabilityContractParser.parse("rkcc-java", json);
        assertTrue(caps.available());
        assertEquals("RKCC Java Compiler", caps.compilerName());
        assertTrue(caps.sourceCompilation());
        assertTrue(caps.tokenExport());
        assertTrue(caps.astExport());
        assertTrue(caps.assemblyGeneration());
        assertFalse(caps.irExport());
        assertFalse(caps.programExecution());
        assertTrue(caps.supportedTargets().contains(TargetPlatform.LINUX_X86_64));
        assertFalse(caps.warnings().isEmpty());
        assertTrue(caps.acceleration().supported());
        assertTrue(caps.acceleration().caching());
        assertFalse(caps.acceleration().incrementalCompilation());
        assertTrue(caps.acceleration().parallelCompilation());
        assertEquals("--cache", caps.acceleration().cacheFlag());
        assertTrue(caps.optimization().supported());
        assertEquals(1, caps.optimization().supportedPasses().size());
        assertEquals("dce", caps.optimization().supportedPasses().get(0).id());
        assertTrue(caps.optimization().supportedLevels().contains(OptimizationLevel.STANDARD));
    }

    @Test
    void rejectsUnsupportedSchemaVersionAndEmptyPayloads() {
        assertThrows(IOException.class, () -> CompilerCapabilityContractParser.parse("rkcc-java", ""));
        assertThrows(IOException.class, () -> CompilerCapabilityContractParser.parse("rkcc-java", "{\"schemaVersion\": 99}"));
        assertThrows(IOException.class, () -> CompilerCapabilityContractParser.parse("rkcc-java", "{not-valid-json"));
    }

    @Test
    void parsesCompilerStageJsonExporterSnapshotWithTokensAstDiagnosticsAndAssembly() throws IOException {
        Path source = Path.of("Demo.java");
        String exporterJson = """
            {
              "success": false,
              "sourceName": "Demo.java",
              "targetArchitecture": "linux-x86_64",
              "failedStage": "SEMANTIC",
              "diagnostics": [
                {
                  "code": "SEM-001",
                  "severity": "ERROR",
                  "phase": "SEMANTIC",
                  "message": "Type mismatch: cannot assign float to int",
                  "location": { "line": 4, "column": 9 }
                }
              ],
              "tokens": [
                { "type": "KEYWORD", "lexeme": "int", "line": 4, "column": 5 }
              ],
              "ast": {
                "nodeKind": "Program",
                "name": "Demo",
                "line": 1,
                "column": 1,
                "children": [
                  { "nodeKind": "VarDecl", "name": "x", "line": 4, "column": 5, "children": [] }
                ]
              },
              "assembly": "section .text\\nglobal _start\\n_start:\\n    ret\\n",
              "metrics": {
                "compilationTimeMs": 14.5,
                "stageTimings": {
                  "LEXICAL": 2.0,
                  "SYNTAX": 4.5,
                  "SEMANTIC": 8.0
                }
              }
            }
            """;

        var parsed = CompilerContractResultParser.parseJsonSnapshot(exporterJson, source);
        assertTrue(parsed.parsedStructuredJson());
        assertFalse(parsed.success());
        assertEquals(CompilationStage.SEMANTIC, parsed.failedStage());
        assertEquals(1, parsed.diagnostics().size());
        CompilerDiagnostic diag = parsed.diagnostics().get(0);
        assertEquals(DiagnosticSeverity.ERROR, diag.severity());
        assertEquals(4, diag.line());
        assertEquals(9, diag.column());
        assertEquals(1, parsed.tokens().size());
        assertEquals("KEYWORD", parsed.tokens().get(0).type());
        assertNotNull(parsed.astRoot());
        assertEquals("Program", parsed.astRoot().nodeKind());
        assertEquals(1, parsed.astRoot().children().size());
        assertTrue(parsed.assemblyText().contains("global _start"));
        assertEquals(14.5, parsed.compilerReportedTotalMs());
        assertEquals(2.0, parsed.stageTimingsMs().get(CompilationStage.LEXICAL));
        assertNull(parsed.accelerationReport());
        assertNull(parsed.optimizationReport());
    }

    @Test
    void parsesJavacAndBoolCompilerDiagnosticsWithoutFabricatingMissingLocations() {
        Path src = Path.of("Broken.java");
        String javacOut = "Broken.java:7:12: error: ';' expected\nNote: extra info without line\n";
        List<CompilerDiagnostic> javacDiags = CompilerContractResultParser.parseJavacTextOutput(javacOut, src);
        assertFalse(javacDiags.isEmpty());
        assertEquals(DiagnosticSeverity.ERROR, javacDiags.get(0).severity());
        assertEquals(7, javacDiags.get(0).line());
        assertEquals(12, javacDiags.get(0).column());
        assertTrue(javacDiags.get(0).hasSourceLocation());

        String boolOut = "Semantic error at 3:5: Undefined boolean identifier 'flag'\nSyntax error: Missing semicolon";
        List<CompilerDiagnostic> boolDiags = CompilerContractResultParser.parseBoolCompilerOutput(boolOut, src);
        assertEquals(2, boolDiags.size());
        assertEquals(CompilationStage.SEMANTIC, boolDiags.get(0).stage());
        assertEquals(3, boolDiags.get(0).line());
        assertEquals(5, boolDiags.get(0).column());
        assertFalse(boolDiags.get(1).hasSourceLocation());
        assertEquals(0, boolDiags.get(1).line());
    }

    @Test
    void classifiesArtifactsAndMarksStaleCorrectly() {
        assertEquals(ArtifactType.ASSEMBLY, ArtifactType.classifyFileName("out.asm"));
        assertEquals(ArtifactType.BYTECODE, ArtifactType.classifyFileName("Main.class"));
        assertEquals(ArtifactType.OBJECT, ArtifactType.classifyFileName("main.o"));
        assertEquals(ArtifactType.AST_JSON, ArtifactType.classifyFileName("ast-dump.ast.json"));

        CompilerArtifact fresh = new CompilerArtifact(
            Path.of("out.asm"), ArtifactType.ASSEMBLY, 128, Instant.now(), "b-1", false, false, "nasm"
        );
        CompilerArtifact stale = fresh.markStale();
        assertFalse(fresh.stale());
        assertTrue(stale.stale());
        assertEquals(128, stale.sizeBytes());
    }
}
