package compiler.nativecode.codegen;

import compiler.nativecode.*;
import compiler.nativecode.tree.*;

public final class AssemblyCallCheck {
    public void check(String assembly) {
        int alignment = 8;
        for (String line : assembly.split("\\R")) {
            String instruction = line.trim();
            if (instruction.equals("push rbp")) alignment = 0;
            else if (instruction.equals("push rax")) alignment = (alignment + 8) % 16;
            else if (instruction.startsWith("pop ") && !instruction.equals("pop rbp")) {
                alignment = (alignment + 8) % 16;
            } else if (instruction.startsWith("sub rsp, ") || instruction.startsWith("add rsp, ")) {
                int amount = Integer.parseInt(instruction.substring(9));
                alignment = (alignment + amount) % 16;
            } else if (instruction.equals("mov rsp, rbp")) alignment = 0;
            else if (instruction.equals("pop rbp")) alignment = 8;
            else if (instruction.equals("and rsp, -16")) alignment = 0;
            else if (instruction.startsWith("call ") && alignment != 0) {
                throw new IllegalStateException("Unaligned call: " + instruction);
            }
        }
    }
}
