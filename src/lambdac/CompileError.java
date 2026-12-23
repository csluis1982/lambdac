package lambdac;

/** A compile-time error (lexing, parsing or name resolution) with a source line. */
public class CompileError extends RuntimeException {
    private final int line;

    public CompileError(int line, String message) {
        super(message);
        this.line = line;
    }

    public int line() {
        return line;
    }

    @Override
    public String toString() {
        return (line > 0 ? "line " + line + ": " : "") + getMessage();
    }
}
