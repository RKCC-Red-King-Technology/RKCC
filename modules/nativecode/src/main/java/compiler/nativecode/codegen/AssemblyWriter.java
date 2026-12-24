package compiler.nativecode.codegen;

final class AssemblyWriter {
    private final StringBuilder text = new StringBuilder();
    private int nextLabel;

    void line(String line) {
        text.append(line).append('\n');
    }

    void label(String name) {
        line(name + ":");
    }

    String newLabel(String prefix) {
        return "rkcc_" + prefix + "_" + nextLabel++;
    }

    @Override
    public String toString() {
        return text.toString();
    }
}