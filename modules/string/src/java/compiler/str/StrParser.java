package compiler.str;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

class StrParser extends TypeParser {
    private ArrayList<Declaration> declarations;

    private static final List<String> JAVA_KEYWORDS = Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
            "class", "const", "continue", "default", "do", "double", "else", "enum",
            "extends", "final", "finally", "float", "for", "goto", "if", "implements",
            "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static",
            "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
            "transient", "try", "void", "volatile", "while", "_",
            "true", "false", "null");

    public void read_Tokens(ArrayList<Token> tokens) {
        super.read_Tokens(tokens);
        this.declarations = new ArrayList<Declaration>();
    }
    protected void parseStatement() throws StrCompileException {
        Declaration d = parseDeclaration();
        declarations.add(d);
    }
    private Declaration parseDeclaration() throws StrCompileException {
        expect(Token.STRING_KW, "'String'");
        Token nameToken = expect(Token.ID, "variable name");
        if (JAVA_KEYWORDS.contains(nameToken.getText())) {
            throw new StrCompileException("'" + nameToken.getText()
                    + "' is a Java keyword and cannot be used as a variable name", nameToken.getPosition());
        }
        expect(Token.EQUALS, "'='");
        Expr value = parseExpr();
        expect(Token.SEMI, "';'");

        Declaration d = new Declaration();
        d.read_Declaration(nameToken.getText(), value, nameToken.getPosition());
        return d;
    }
    private Expr parseExpr() throws StrCompileException {
        Expr left = parsePrimary();
        int count = 0;

        while (current().getType().equals(Token.PLUS)) {
            count++;
            if (count > 1000) {
                throw new StrCompileException("Expression is too long", current().getPosition());
            }
            pos++;
            Expr right = parsePrimary();

            Concat c = new Concat();
            c.read_Concat(left, right);
            left = c;
        }
        return left;
    }
    private Expr parsePrimary() throws StrCompileException {
        Token t = current();

        if (t.getType().equals(Token.STRING_LIT)) {
            pos++;
            StringLiteral s = new StringLiteral();
            s.read_StringLiteral(t.getText());
            return s;
        } else if (t.getType().equals(Token.ID) && !JAVA_KEYWORDS.contains(t.getText())) {
            pos++;
            VarRef v = new VarRef();
            v.read_VarRef(t.getText(), t.getPosition());
            return v;
        } else {
            throw new StrCompileException("Expected a string or variable but found '" + t.getText() + "'", t.getPosition());
        }
    }
    public ArrayList<Declaration> getDeclarations() {
        return declarations;
    }
    public void display() {
        for (int i = 0; i < declarations.size(); i++) {
            declarations.get(i).display();
        }
    }
}
