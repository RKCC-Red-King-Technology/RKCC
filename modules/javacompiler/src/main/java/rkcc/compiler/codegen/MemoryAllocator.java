package rkcc.compiler.codegen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericType;

/** Allocates static .bss variable slots (scoped) and deduplicated .rodata IEEE 754 constants. */
public class MemoryAllocator {
    private final List<Map<String, String>> scopes = new ArrayList<>();
    private final Map<String, NumericType> labelTypes = new LinkedHashMap<>();
    private final Map<String, String> rootVariables = new LinkedHashMap<>();
    private final Map<Integer, String> floatConstants = new LinkedHashMap<>();
    private final Map<Long, String> doubleConstants = new LinkedHashMap<>();
    private boolean floatingPointUsed;
    private boolean floatingSignMaskNeeded;
    private int suffixCounter = 1;

    public MemoryAllocator() {
        enterScope();
    }

    public void enterScope() {
        scopes.add(new HashMap<>());
    }

    public void exitScope() {
        if (scopes.size() <= 1) {
            throw new AssemblyException("Cannot exit root scope");
        }
        scopes.remove(scopes.size() - 1);
    }

    public void markFloatingPointUsed() {
        this.floatingPointUsed = true;
    }

    public void markFloatingSignMaskNeeded() {
        this.floatingPointUsed = true;
        this.floatingSignMaskNeeded = true;
    }

    public boolean hasFloatingPoint() {
        return floatingPointUsed
                || !floatConstants.isEmpty()
                || !doubleConstants.isEmpty()
                || labelTypes.values().stream().anyMatch(NumericType::isFloatingPoint);
    }

    public String floatConstantLabel(int rawBits) {
        floatingPointUsed = true;
        return floatConstants.computeIfAbsent(
                rawBits,
                bits -> "__f32_" + floatConstants.size());
    }

    public String doubleConstantLabel(long rawBits) {
        floatingPointUsed = true;
        return doubleConstants.computeIfAbsent(
                rawBits,
                bits -> "__f64_" + doubleConstants.size());
    }

    public String declare(String name, NumericType type) {
        if (name == null || name.isBlank()) {
            throw new AssemblyException("Variable name must not be blank");
        }
        if (type == null) {
            throw new AssemblyException("Variable type must not be null for: " + name);
        }
        if (type.isFloatingPoint()) {
            floatingPointUsed = true;
        }
        Map<String, String> currentScope = scopes.get(scopes.size() - 1);
        if (currentScope.containsKey(name)) {
            throw new AssemblyException("Variable already declared in current scope: " + name);
        }

        String sanitized = sanitizeNasmIdentifier(name);
        String label = "v_" + sanitized;
        if (labelTypes.containsKey(label)) {
            label = "v_" + sanitized + "_" + (suffixCounter++);
        }
        currentScope.put(name, label);
        labelTypes.put(label, type);
        if (scopes.size() == 1) {
            rootVariables.put(name, label);
        }
        return label;
    }

    public String lookupLabel(String name) {
        for (int i = scopes.size() - 1; i >= 0; i--) {
            String label = scopes.get(i).get(name);
            if (label != null) {
                return label;
            }
        }
        throw new AssemblyException("Undeclared variable: " + name);
    }

    public NumericType lookupType(String name) {
        return labelTypes.get(lookupLabel(name));
    }

    public String operand(String name) {
        String label = lookupLabel(name);
        NumericType type = labelTypes.get(label);
        String size;
        if (type instanceof IntegerType intType) {
            size = switch (intType) {
                case BYTE -> "byte";
                case SHORT, CHAR -> "word";
                case INT -> "dword";
                case LONG -> "qword";
            };
        } else if (type == FloatingPointType.FLOAT) {
            size = "dword";
        } else {
            size = "qword";
        }
        return size + " [" + label + "]";
    }

    public Map<String, String> getRootVariables() {
        return rootVariables;
    }

    public NumericType getTypeByLabel(String label) {
        return labelTypes.get(label);
    }

    private static String sanitizeNasmIdentifier(String name) {
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if ((ch >= 'a' && ch <= 'z')
                    || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '_') {
                sb.append(ch);
            } else {
                sb.append("_u").append(Integer.toHexString(ch)).append('_');
            }
        }
        return sb.toString();
    }

    public void emitBss(AssemblyEmitter emitter) {
        for (Map.Entry<String, NumericType> entry : labelTypes.entrySet()) {
            String label = entry.getKey();
            NumericType type = entry.getValue();
            if (type instanceof IntegerType intType) {
                switch (intType) {
                    case BYTE -> emitter.raw("    " + label + ": resb 1");
                    case SHORT, CHAR -> {
                        emitter.raw("    alignb 2");
                        emitter.raw("    " + label + ": resw 1");
                    }
                    case INT -> {
                        emitter.raw("    alignb 4");
                        emitter.raw("    " + label + ": resd 1");
                    }
                    case LONG -> {
                        emitter.raw("    alignb 8");
                        emitter.raw("    " + label + ": resq 1");
                    }
                }
            } else if (type == FloatingPointType.FLOAT) {
                emitter.raw("    alignb 4");
                emitter.raw("    " + label + ": resd 1");
            } else {
                emitter.raw("    alignb 8");
                emitter.raw("    " + label + ": resq 1");
            }
        }
    }

    public boolean hasRodataConstants() {
        return !floatConstants.isEmpty() || !doubleConstants.isEmpty() || floatingSignMaskNeeded;
    }

    public void emitRodata(AssemblyEmitter emitter) {
        if (!hasRodataConstants()) {
            return;
        }
        emitter.section(".rodata");
        if (floatingSignMaskNeeded) {
            emitter.raw("    align 16");
            emitter.raw("    __f32_sign_mask: dd 0x80000000, 0, 0, 0");
            emitter.raw("    align 16");
            emitter.raw("    __f64_sign_mask: dq 0x8000000000000000, 0");
        }
        for (Map.Entry<Integer, String> entry : floatConstants.entrySet()) {
            emitter.raw("    align 4");
            emitter.raw("    " + entry.getValue() + ": dd 0x" + Integer.toHexString(entry.getKey()));
        }
        for (Map.Entry<Long, String> entry : doubleConstants.entrySet()) {
            emitter.raw("    align 8");
            emitter.raw("    " + entry.getValue() + ": dq 0x" + Long.toHexString(entry.getKey()));
        }
    }
}
