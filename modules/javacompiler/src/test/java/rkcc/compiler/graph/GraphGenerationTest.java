package rkcc.compiler.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.integration.AstSemanticAdapter;
import rkcc.compiler.ir.AstToTacGenerator;
import rkcc.compiler.ir.TacInstruction;
import rkcc.compiler.ir.TacMetadata;
import rkcc.compiler.ir.TacOpcode;
import rkcc.compiler.ir.TacOperand;
import rkcc.compiler.ir.TacProgram;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticAnalyzer;
import rkcc.compiler.semantic.SemanticNode;
import rkcc.compiler.types.IntegerType;

class GraphGenerationTest {
    private static final Lexer LEXER = new Lexer();
    private static final Parser PARSER = new Parser();
    private static final AstSemanticAdapter ADAPTER = new AstSemanticAdapter();
    private static final SemanticAnalyzer ANALYZER = new SemanticAnalyzer();
    private static final AstToTacGenerator TAC_GEN = new AstToTacGenerator();
    private static final DependencyGraphBuilder DEP_BUILDER = new DependencyGraphBuilder();
    private static final ControlFlowGraphBuilder CFG_BUILDER = new ControlFlowGraphBuilder();
    private static final CallGraphBuilder CALL_BUILDER = new CallGraphBuilder();

    private static TacProgram compile(String source) {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilationUnit ast = PARSER.parse(LEXER.tokenizeToStream(source, diagnostics), diagnostics);
        SemanticNode sem = ADAPTER.adapt(ast);
        SemanticAnalysisResult res = ANALYZER.analyze(sem, diagnostics);
        assertTrue(res.success());
        return TAC_GEN.generate(sem, res, "graph.java");
    }

    @Test
    void buildsRawWarWawDependenciesAcrossVariableReassignments() {
        String source = """
                int a = 1;
                int b = a + 2;
                a = 10;
                int c = a + b;
                """;
        TacProgram tac = compile(source);
        DependencyGraph graph = DEP_BUILDER.build(tac);
        graph.validateAgainst(tac);

        assertEquals(tac.instructions().size(), graph.nodes().size());
        // Check RAW (a=1 -> b=a+2, a=10 -> c=a+b), WAR (b=a+2 -> a=10), WAW (a=1 -> a=10)
        assertTrue(graph.edges().stream().anyMatch(
                e -> e.kind() == DependencyKind.RAW && e.symbol().equals("a")));
        assertTrue(graph.edges().stream().anyMatch(
                e -> e.kind() == DependencyKind.WAR && e.symbol().equals("a")));
        assertTrue(graph.edges().stream().anyMatch(
                e -> e.kind() == DependencyKind.WAW && e.symbol().equals("a")));

        // Verify c's read of 'a' links to reassignment a=10 (index 3), NOT first declaration a=1 (index 0)
        int aSecondDefIdx = 3; // 0: a=1, 1: t0=a+2, 2: b=t0, 3: a=10, 4: t1=a+b
        int t1Idx = 4;
        assertTrue(graph.edges().stream().anyMatch(e ->
                e.kind() == DependencyKind.RAW
                        && e.symbol().equals("a")
                        && e.sourceNodeId().equals("inst_" + aSecondDefIdx)
                        && e.targetNodeId().equals("inst_" + t1Idx)));
        assertFalse(graph.edges().stream().anyMatch(e ->
                e.kind() == DependencyKind.RAW
                        && e.symbol().equals("a")
                        && e.sourceNodeId().equals("inst_0")
                        && e.targetNodeId().equals("inst_" + t1Idx)));
    }

    @Test
    void buildsStraightLineCfgAndHandlesBranchReadyIrWithLoops() {
        TacProgram straight = compile("int a = 1; int b = a + 2;");
        ControlFlowGraph cfg = CFG_BUILDER.build(straight);
        cfg.validate();

        assertEquals(3, cfg.blocks().size()); // ENTRY, B0, EXIT
        assertFalse(cfg.hasLoops());
        assertEquals(cfg.blocks().size(), cfg.reachableBlockIds().size());
        assertFalse(cfg.unsupportedControlFlowFeatures().isEmpty());

        // Branch-ready IR with conditional backward loop edge
        TacOperand.VariableOperand x = new TacOperand.VariableOperand("x", "x", IntegerType.INT, true);
        TacOperand.ConstantOperand one = TacOperand.ConstantOperand.ofIntegral(IntegerType.INT, BigInteger.ONE);
        TacMetadata meta = TacMetadata.of(null, "B0", false);
        TacProgram loopIr = TacProgram.fromInstructions(
                "loop.ir",
                List.of(
                        TacInstruction.assign(0, x, one, IntegerType.INT, meta),
                        TacInstruction.label(1, "L_HEAD", meta),
                        TacInstruction.binary(2, TacOpcode.SUB, x, x, one, IntegerType.INT, meta),
                        TacInstruction.branch(3, true, x, "L_HEAD", meta)
                ),
                0,
                List.of("x"),
                List.of("x"));
        ControlFlowGraph loopCfg = CFG_BUILDER.build(loopIr);
        loopCfg.validate();
        assertTrue(loopCfg.hasLoops());
        assertFalse(loopCfg.backEdges().isEmpty());

        DependencyGraph loopDep = DEP_BUILDER.build(loopIr, loopCfg);
        loopDep.validateAgainst(loopIr);
        assertTrue(loopDep.edges().stream().anyMatch(DependencyGraph.Edge::interBlock));
    }

    @Test
    void reportsBlockedCallGraphForScriptProgramsAndSupportsSyntheticMethodCallGraphs() {
        TacProgram straight = compile("int a = 1;");
        CallGraph blocked = CALL_BUILDER.buildForProgram(straight);
        assertFalse(blocked.supported());
        assertTrue(blocked.blockedReason().isPresent());
        assertTrue(blocked.methods().isEmpty());

        CallGraph synthetic = CALL_BUILDER.fromMethodSpecs(
                "synthetic.java",
                List.of(
                        new CallGraphBuilder.MethodCallSpec("m_main", "main", "main()", true,
                                List.of("m_helper", "m_helper")),
                        new CallGraphBuilder.MethodCallSpec("m_helper", "helper", "helper()", false,
                                List.of("m_helper")),
                        new CallGraphBuilder.MethodCallSpec("m_dead", "dead", "dead()", false,
                                List.of())
                ));
        assertTrue(synthetic.supported());
        assertTrue(synthetic.reachableMethodIds().contains("m_main"));
        assertTrue(synthetic.reachableMethodIds().contains("m_helper"));
        assertFalse(synthetic.reachableMethodIds().contains("m_dead"));
        assertTrue(synthetic.edges().stream().anyMatch(
                e -> e.kind() == CallGraph.CallKind.RECURSIVE && e.callerId().equals("m_helper")));
        assertTrue(synthetic.edges().stream().anyMatch(
                e -> e.kind() == CallGraph.CallKind.DIRECT && e.callSiteCount() == 2));
    }
}
