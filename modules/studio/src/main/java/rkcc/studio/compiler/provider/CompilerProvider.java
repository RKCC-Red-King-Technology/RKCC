package rkcc.studio.compiler.provider;

import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.execution.CompilationRequest;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.execution.CompilerProcessManager;
import rkcc.studio.compiler.execution.ExecutionRequest;
import rkcc.studio.compiler.execution.ExecutionResult;
import rkcc.studio.compiler.toolchain.ToolchainReport;

import java.nio.file.Path;

/**
 * Abstraction decoupling RKCC Studio's compiler UI, metrics, and benchmarking services from specific
 * compiler backends (`rkcc-java`, `rkcc-boolean`, `standard-java`, or future team integrations).
 */
public interface CompilerProvider {

    String id();

    String displayName();

    String description();

    CompilerCapabilities detectCapabilities(
        Path workspaceRoot,
        CompilerConfiguration config,
        ToolchainReport toolchain
    );

    CompilationResult compile(
        CompilationRequest request,
        ToolchainReport toolchain,
        CompilerCapabilities capabilities,
        CompilerProcessManager processManager
    );

    ExecutionResult execute(
        ExecutionRequest request,
        CompilerConfiguration config,
        ToolchainReport toolchain,
        CompilerProcessManager processManager
    );
}
