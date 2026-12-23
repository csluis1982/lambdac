package lambdac;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns source text into tokens.
 *
 * Comments run from '#' or "--" to the end of the line.
 */
public final class Lexer {
    private final String src;
    private int pos = 0;
    private int line = 1;

    public Lexer(String src) {
        this.src = src;
    }

    public static List<Token> tokenize(String src) {
        Lexer lx = new Lexer(src);
        List<Token> out = new ArrayList<>();
        Token t;
        do {
            t = lx.next();
            out.add(t);
        } while (t.type() != Token.Type.EOF);
        return out;
    }

    private char peek(int k) {
        int i = pos + k;
        return i < src.length() ? src.charAt(i) : '\0';
    }

    private Token tok(Token.Type type, String text) {
        return new Token(type, text, 0, line);
    }

    public Token next() {
        skipSpaceAndComments();
        if (pos >= src.length()) return tok(Token.Type.EOF, "");
        char c = src.charAt(pos);

        switch (c) {
            case '\\', 'λ' -> { pos++; return tok(Token.Type.LAMBDA, String.valueOf(c)); }
            case '.' -> { pos++; return tok(Token.Type.DOT, "."); }
            case '(' -> { pos++; return tok(Token.Type.LPAREN, "("); }
            case ')' -> { pos++; return tok(Token.Type.RPAREN, ")"); }
            case ';' -> { pos++; return tok(Token.Type.SEMI, ";"); }
            case '"' -> { return string(); }
            default -> { }
        }

        if (Character.isDigit(c)) return number();
        if (Character.isLetter(c) || c == '_') return identOrKeyword();

        // operators (longest match first)
        String two = pos + 1 < src.length() ? src.substring(pos, pos + 2) : "";
        switch (two) {
            case "->" -> { pos += 2; return tok(Token.Type.DOT, "->"); }
            case "==", "!=", "<=", ">=", "++" -> { pos += 2; return tok(Token.Type.OP, two); }
            default -> { }
        }
        switch (c) {
            case '=' -> { pos++; return tok(Token.Type.EQUALS, "="); }
            case '+', '-', '*', '/', '%', '<', '>' -> { pos++; return tok(Token.Type.OP, String.valueOf(c)); }
            default -> throw new CompileError(line, "unexpected character '" + c + "'");
        }
    }

    private void skipSpaceAndComments() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == '\n') { line++; pos++; }
            else if (Character.isWhitespace(c)) pos++;
            else if (c == '#' || (c == '-' && peek(1) == '-')) {
                while (pos < src.length() && src.charAt(pos) != '\n') pos++;
            } else break;
        }
    }

    private Token number() {
        int start = pos;
        while (Character.isDigit(peek(0))) pos++;
        if (peek(0) == '.' && Character.isDigit(peek(1))) {
            pos++;
            while (Character.isDigit(peek(0))) pos++;
        }
        if ((peek(0) == 'e' || peek(0) == 'E')
                && (Character.isDigit(peek(1)) || ((peek(1) == '-' || peek(1) == '+') && Character.isDigit(peek(2))))) {
            pos += 2;
            while (Character.isDigit(peek(0))) pos++;
        }
        String text = src.substring(start, pos);
        return new Token(Token.Type.NUMBER, text, Double.parseDouble(text), line);
    }

    private Token identOrKeyword() {
        int start = pos;
        while (Character.isLetterOrDigit(peek(0)) || peek(0) == '_' || peek(0) == '\'') pos++;
        String text = src.substring(start, pos);
        Token.Type type = switch (text) {
            case "let" -> Token.Type.LET;
            case "in" -> Token.Type.IN;
            case "if" -> Token.Type.IF;
            case "then" -> Token.Type.THEN;
            case "else" -> Token.Type.ELSE;
            default -> Token.Type.IDENT;
        };
        return tok(type, text);
    }

    private Token string() {
        int startLine = line;
        pos++; // opening quote
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= src.length()) throw new CompileError(startLine, "unterminated string literal");
            char c = src.charAt(pos++);
            if (c == '"') break;
            if (c == '\n') line++;
            if (c == '\\') {
                if (pos >= src.length()) throw new CompileError(startLine, "unterminated string literal");
                char e = src.charAt(pos++);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    default -> throw new CompileError(line, "unknown escape '\\" + e + "'");
                }
            } else sb.append(c);
        }
        return new Token(Token.Type.STRING, sb.toString(), 0, startLine);
    }
}
