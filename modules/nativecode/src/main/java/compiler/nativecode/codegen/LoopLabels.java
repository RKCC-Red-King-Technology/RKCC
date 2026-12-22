package compiler.nativecode.codegen;

final class LoopLabels {
    private final String condition;
    private final String end;
    private final LoopLabels outer;

    LoopLabels(AssemblyWriter code, LoopLabels outer) {
        condition = code.newLabel("while_condition");
        end = code.newLabel("while_end");
        this.outer = outer;
    }

    String getCondition() {
        return condition;
    }

    String getEnd() {
        return end;
    }

    LoopLabels getOuter() {
        return outer;
    }
}
