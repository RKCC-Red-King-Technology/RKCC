package compiler.nativecode.codegen;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

final class DataSectionBuilder {
    private final Map<String, String> names = new LinkedHashMap<String, String>();

    String nameLabel(String name) {
        if (!names.containsKey(name)) names.put(name, "rkcc_name_" + names.size());
        return names.get(name);
    }

    void writeNames(AssemblyWriter code) {
        if (names.isEmpty()) return;
        code.line("section .data");
        for (Map.Entry<String, String> entry : names.entrySet()) {
            StringBuilder bytes = new StringBuilder();
            for (byte value : entry.getKey().getBytes(StandardCharsets.UTF_8)) {
                bytes.append(value & 255).append(", ");
            }
            code.line(entry.getValue() + ": db " + bytes + "0");
        }
    }

    void write(AssemblyWriter code) {
        write(code, null);
    }

    void write(AssemblyWriter code, String divisionMessage) {
        code.line("section .data");
        code.line("print_format: db \"%ld\", 10, 0");
        code.line("named_print_format: db \"%s=%ld\", 10, 0");
        if (divisionMessage == null) {
            code.line("division_error: db 'Exception in thread \"main\" java.lang.ArithmeticException: / by zero', 10");
        } else {
            StringBuilder bytes = new StringBuilder();
            for (byte value : divisionMessage.getBytes(StandardCharsets.UTF_8)) {
                bytes.append(value & 255).append(", ");
            }
            code.line("division_error: db " + bytes + "10");
        }
        code.line("division_error_length equ $ - division_error");
    }
}
