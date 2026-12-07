package compiler.str;

class Token {
    public static final String STRING_KW  = "STRING_KW";
    public static final String ID         = "ID";
    public static final String STRING_LIT = "STRING_LIT";
    public static final String EQUALS     = "EQUALS";
    public static final String PLUS       = "PLUS";
    public static final String SEMI       = "SEMI";
    public static final String EOF        = "EOF";

    private String type;
    private String text;
    private int position;

    public void read_Token(String type, String text) {
        read_Token(type, text, 0);
    }

    public void read_Token(String type, String text, int position) {
        this.type = type;
        this.text = text;
        this.position = position;
    }
    public String getType() {
        return type;
    }
    public String getText() {
        return text;
    }
    public int getPosition() {
        return position;
    }
    public void display() {
        System.out.println("Type: " + type + ", Text: " + text);
    }
}
