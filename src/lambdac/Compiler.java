package lambdac;

import java.util.List;

/** Runs the whole pipeline: source → tokens → AST → IR → C and NASM. */
public final class Compiler {
    private Compiler() { }

    public record Result(List<Token> tokens, Ast.Program ast, Ir.Program ir, String c, String nasm) {
        public String tokenDump() {
            StringBuilder sb = new StringBuilder();
            for (Token t : tokens) sb.append(t).append('\n');
            return sb.toString();
        }

        public String astDump() {
            return Ast.tree(ast);
        }

        public String irDump() {
            return Ir.dump(ir);
        }
    }

    /** @throws CompileError on a lexical, syntax or name error */
    public static Result compile(String source, String sourceName) {
        List<Token> tokens = Lexer.tokenize(source);
        Ast.Program ast = new Parser(tokens).program();
        if (ast.items().isEmpty()) throw new CompileError(1, "the program is empty");
        Ir.Program ir = ClosureConverter.convert(ast);
        String c = CBackend.generate(ir, sourceName);
        String nasm = NasmBackend.generate(ir, sourceName);
        return new Result(tokens, ast, ir, c, nasm);
    }
}
