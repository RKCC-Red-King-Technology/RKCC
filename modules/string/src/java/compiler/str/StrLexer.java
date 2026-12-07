package compiler.str;
import java.util.ArrayList;

class StrLexer {
    private String source;
    private int pos;
    private ArrayList<Token> tokens;

    public void read_Source(String source) {
        this.source = source;
        this.pos = 0;
        this.tokens = new ArrayList<Token>();
    }
    private void addToken(String type, String text, int position) {
        Token t = new Token();
        t.read_Token(type, text, position);
        tokens.add(t);
    }
    private boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
    private boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }
    private char readEscape(int stringStart) throws StrCompileException {
        int backslash = pos;
        pos++;
        if (pos >= source.length() || source.charAt(pos) == '\n' || source.charAt(pos) == '\r') {
            throw new StrCompileException("Unterminated string", stringStart);
        }
        char e = source.charAt(pos);
        pos++;

        if (e == 'n') {
            return '\n';
        } else if (e == 't') {
            return '\t';
        } else if (e == 'r') {
            return '\r';
        } else if (e == 'b') {
            return '\b';
        } else if (e == 'f') {
            return '\f';
        } else if (e == '0') {
            return '\0';
        } else if (e == '"') {
            return '"';
        } else if (e == '\'') {
            return '\'';
        } else if (e == '\\') {
            return '\\';
        } else {
            throw new StrCompileException("Invalid escape sequence '\\" + e + "'", backslash);
        }
    }
    public void tokenize() throws StrCompileException {
        while (pos < source.length()) {
            char c = source.charAt(pos);

            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else if (isAsciiLetter(c) || c == '_') {
                int start = pos;
                while (pos < source.length()
                        && (isAsciiLetter(source.charAt(pos)) || isAsciiDigit(source.charAt(pos)) || source.charAt(pos) == '_')) {
                    pos++;
                }
                String word = source.substring(start, pos);

                if (word.equals("String")) {
                    addToken(Token.STRING_KW, word, start);
                } else {
                    addToken(Token.ID, word, start);
                }
            } else if (Character.isLetter(c) || c == '$') {
                throw new StrCompileException("Identifiers may only use ASCII letters, digits and '_' (found '"
                        + c + "')", pos);
            } else if (c == '"') {
                int start = pos;
                pos++;
                StringBuilder text = new StringBuilder();

                while (true) {
                    if (pos >= source.length() || source.charAt(pos) == '\n' || source.charAt(pos) == '\r') {
                        throw new StrCompileException("Unterminated string", start);
                    }
                    char ch = source.charAt(pos);
                    if (ch == '"') {
                        break;
                    } else if (ch == '\\') {
                        text.append(readEscape(start));
                    } else {
                        text.append(ch);
                        pos++;
                    }
                }

                addToken(Token.STRING_LIT, text.toString(), start);
                pos++;
            } else if (c == '=') {
                addToken(Token.EQUALS, "=", pos);
                pos++;
            } else if (c == '+') {
                addToken(Token.PLUS, "+", pos);
                pos++;
            } else if (c == ';') {
                addToken(Token.SEMI, ";", pos);
                pos++;
            } else {
                throw new StrCompileException("Unknown character '" + c + "'", pos);
            }
        }
        addToken(Token.EOF, "", source.length());
    }
    public ArrayList<Token> getTokens() {
        return tokens;
    }

    public void display() {
        for (int i = 0; i < tokens.size(); i++) {
            tokens.get(i).display();
        }
    }
}
