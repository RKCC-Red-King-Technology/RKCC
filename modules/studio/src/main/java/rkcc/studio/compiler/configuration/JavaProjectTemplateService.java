package rkcc.studio.compiler.configuration;

import rkcc.studio.compiler.capabilities.TargetPlatform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Generates clean, runnable Java / RKCC starter project structures safely without overwriting
 * existing folders or committing machine-specific compiler paths.
 */
public final class JavaProjectTemplateService {

    public enum ProjectTemplate {
        BASIC_ARITHMETIC(
            "basic-arithmetic",
            "Basic Arithmetic (RKCC & Standard Java)",
            "Standard Java class & RKCC arithmetic compatible expressions",
            true,
            false
        ),
        PRIMITIVE_CASTING(
            "primitive-casting",
            "Primitive Data Types & Explicit Casts",
            "byte, short, char, int, long, float, and double conversions",
            true,
            false
        ),
        CONDITIONALS_LOOPS(
            "conditionals-loops",
            "Conditional Statements & Loops (Standard Java)",
            "Standard JDK if/else and loop benchmark sample (JVM target)",
            false,
            false
        ),
        PROGRAM_OUTPUT(
            "program-output",
            "Basic Program Output (Standard Java)",
            "Standard console output with args and computation summary",
            false,
            false
        ),
        BOOLEAN_LOGIC(
            "boolean-logic",
            "Boolean Logic Expressions (modules/boolean)",
            "Top-level boolean declarations and logic operators for BoolCompiler",
            false,
            true
        );

        private final String id;
        private final String displayName;
        private final String description;
        private final boolean rkccJavaCompatible;
        private final boolean rkccBooleanCompatible;

        ProjectTemplate(
            String id,
            String displayName,
            String description,
            boolean rkccJavaCompatible,
            boolean rkccBooleanCompatible
        ) {
            this.id = id;
            this.displayName = displayName;
            this.description = description;
            this.rkccJavaCompatible = rkccJavaCompatible;
            this.rkccBooleanCompatible = rkccBooleanCompatible;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public String description() {
            return description;
        }

        public boolean isCompatibleWithProvider(String providerId) {
            if ("rkcc-boolean".equalsIgnoreCase(providerId)) {
                return rkccBooleanCompatible;
            }
            if ("rkcc-java".equalsIgnoreCase(providerId)) {
                return rkccJavaCompatible;
            }
            return !rkccBooleanCompatible; // standard-java accepts full Java templates
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    public record CreatedProject(
        Path projectDirectory,
        Path mainSourceFile,
        Path portableConfigFile
    ) {
    }

    private final PortableCompilerConfigRepository configRepository = new PortableCompilerConfigRepository();

    public List<ProjectTemplate> templatesForProvider(String providerId) {
        return List.of(ProjectTemplate.values()).stream()
            .filter(t -> t.isCompatibleWithProvider(providerId))
            .toList();
    }

    public CreatedProject createProject(
        Path parentDirectory,
        String projectName,
        String sourceFileName,
        String providerId,
        TargetPlatform targetPlatform,
        String relativeBuildDir,
        ProjectTemplate template
    ) throws IOException {
        Objects.requireNonNull(parentDirectory, "parentDirectory must not be null");
        if (projectName == null || projectName.isBlank()
            || projectName.contains("..") || projectName.contains("/") || projectName.contains("\\")) {
            throw new IOException("Invalid project folder name.");
        }
        String safeFileName = (sourceFileName == null || sourceFileName.isBlank()) ? "Main.java" : sourceFileName.trim();
        if (safeFileName.contains("..") || safeFileName.contains("/") || safeFileName.contains("\\")) {
            throw new IOException("Invalid main source filename.");
        }
        if (!safeFileName.endsWith(".java")) {
            safeFileName += ".java";
        }
        String className = safeFileName.substring(0, safeFileName.length() - ".java".length());
        Path projectDir = parentDirectory.toAbsolutePath().normalize().resolve(projectName.trim());
        if (Files.exists(projectDir)) {
            throw new IOException("Target project directory already exists (refused overwrite): " + projectDir);
        }

        Path srcDir = projectDir.resolve("src");
        Files.createDirectories(srcDir);
        Path mainFile = srcDir.resolve(safeFileName);
        Files.writeString(mainFile, renderSource(template, className));

        CompilerConfiguration portableCfg = CompilerConfiguration.defaults()
            .withProviderAndTarget(providerId, targetPlatform);
        portableCfg = new CompilerConfiguration(
            portableCfg.activeProviderId(),
            portableCfg.targetPlatform(),
            relativeBuildDir,
            List.of(), List.of(), "", CompilerConfiguration.DEFAULT_RKCC_MAIN_CLASS,
            "", "", "", "", "", "", "",
            portableCfg.acceleration(),
            portableCfg.optimization()
        );
        configRepository.savePortableProjectConfig(projectDir, portableCfg);
        return new CreatedProject(
            projectDir,
            mainFile,
            projectDir.resolve(PortableCompilerConfigRepository.PORTABLE_FILENAME)
        );
    }

    private static String renderSource(ProjectTemplate template, String className) {
        return switch (template) {
            case BASIC_ARITHMETIC -> """
                public class %s {
                    public static void main(String[] args) {
                        int a = 12;
                        int b = 5;
                        int sum = a + b;
                        int diff = a - b;
                        int prod = a * b;
                        int quot = a / b;
                        System.out.println("RKCC Arithmetic -> sum=" + sum + ", diff=" + diff + ", prod=" + prod + ", quot=" + quot);
                    }
                }
                """.formatted(className);
            case PRIMITIVE_CASTING -> """
                public class %s {
                    public static void main(String[] args) {
                        int raw = 300;
                        byte narrowed = (byte) raw;
                        double d = 19.75;
                        int truncated = (int) d;
                        System.out.println("narrowed=" + narrowed + ", truncated=" + truncated + ", d=" + d);
                    }
                }
                """.formatted(className);
            case CONDITIONALS_LOOPS -> """
                public class %s {
                    public static void main(String[] args) {
                        long acc = 0L;
                        for (int i = 1; i <= 1000; i++) {
                            if (i % 2 == 0) {
                                acc += i;
                            }
                        }
                        System.out.println("Even sum 1..1000 = " + acc);
                    }
                }
                """.formatted(className);
            case PROGRAM_OUTPUT -> """
                public class %s {
                    public static void main(String[] args) {
                        System.out.println("RKCC Studio Standard Java Program Output Ready.");
                        System.out.println("Arguments count: " + args.length);
                    }
                }
                """.formatted(className);
            case BOOLEAN_LOGIC -> """
                // Compatible with RKCC modules/boolean (BoolCompiler)
                boolean a = true;
                boolean b = false;
                boolean c = a && !b;
                boolean xorResult = c ^ (a || b);
                boolean eqCheck = xorResult == true;
                """;
        };
    }
}
