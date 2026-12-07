package compiler.str;
class StrCompileException extends Exception {
    private int position;

    public StrCompileException(String message, int position) {
        super(message);
        this.position = position;
    }

    public int getPosition() {
        return position;
    }

    public int getLine(String source) {
        int line = 1;
        for (int i = 0; i < position && i < source.length(); i++) {
            if (source.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    public int getColumn(String source) {
        int column = 1;
        for (int i = 0; i < position && i < source.length(); i++) {
            if (source.charAt(i) == '\n') {
                column = 1;
            } else {
                column++;
            }
        }
        return column;
    }

    public void display() {
        System.out.println("Compile Error: " + getMessage() + " (at position " + position + ")");
    }
    public void display(String source) {
        System.out.println("Compile Error: " + getMessage()
                + " (line " + getLine(source) + ", column " + getColumn(source) + ")");
    }
}
