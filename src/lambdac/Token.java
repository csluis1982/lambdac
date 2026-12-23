package lambdac;

/** A lexical token. */
public record Token(Type type, String text, double number, int line) {

    public enum Type {
        LAMBDA,   // \  or  λ
        DOT,      // .  or  ->
        LPAREN, RPAREN,
        IDENT, NUMBER, STRING,
        EQUALS,   // =  (definitions / let)
        SEMI,     // ;  (separates top-level items)
        OP,       // + - * / % ++ == != < > <= >=
        LET, IN, IF, THEN, ELSE,
        EOF
    }

    @Override
    public String toString() {
        return switch (type) {
            case NUMBER -> String.format("%-4d NUMBER  %s", line, text);
            case STRING -> String.format("%-4d STRING  \"%s\"", line, text);
            case EOF -> String.format("%-4d EOF", line);
            default -> String.format("%-4d %-7s %s", line, type, text);
        };
    }
}
