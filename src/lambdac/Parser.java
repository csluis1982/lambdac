package lambdac;

import java.util.ArrayList;
import java.util.List;

import lambdac.Ast.*;
import lambdac.Token.Type;

/**
 * Recursive-descent parser.
 *
 * <pre>
 * program ::= item { ';' item } [';']
 * item    ::= IDENT {IDENT} '=' expr          -- definition (f x y = ...  means  f = \x y. ...)
 *           | expr                            -- evaluated and printed
 * expr    ::= ('\' | 'λ') IDENT {IDENT} ('.' | '->') expr
 *           | 'let' IDENT {IDENT} '=' expr 'in' expr
 *           | 'if' expr 'then' expr 'else' expr
 *           | cmp
 * cmp     ::= add [ ('=='|'!='|'<'|'>'|'<='|'>=') add ]
 * add     ::= mul { ('+'|'-'|'++') mul }
 * mul     ::= unary { ('*'|'/'|'%') unary }
 * unary   ::= '-' unary | app
 * app     ::= atom { atom } [ lambda | let | if ]  -- left-associative application
 * atom    ::= IDENT | NUMBER | STRING | '(' expr ')' | '(' OP ')'
 * </pre>
 */
public final class Parser {
    private final List<Token> toks;
    private int pos = 0;

    public Parser(List<Token> toks) {
        this.toks = toks;
    }

    public static Program parse(String src) {
        return new Parser(Lexer.tokenize(src)).program();
    }

    // ----------------------------------------------------------------- helpers

    private Token peek() { return toks.get(pos); }
    private Token peek(int k) { return toks.get(Math.min(pos + k, toks.size() - 1)); }
    private boolean at(Type t) { return peek().type() == t; }
    private boolean atOp(String... ops) {
        if (!at(Type.OP)) return false;
        for (String o : ops) if (peek().text().equals(o)) return true;
        return false;
    }
    private Token advance() { return toks.get(pos++); }

    private Token expect(Type t, String what) {
        if (!at(t)) throw error("expected " + what + " but found " + describe(peek()));
        return advance();
    }

    private CompileError error(String msg) {
        return new CompileError(peek().line(), msg);
    }

    private static String describe(Token t) {
        return switch (t.type()) {
            case EOF -> "end of input";
            case STRING -> "string \"" + t.text() + "\"";
            default -> "'" + t.text() + "'";
        };
    }

    // ----------------------------------------------------------------- grammar

    public Program program() {
        List<Item> items = new ArrayList<>();
        while (!at(Type.EOF)) {
            if (at(Type.SEMI)) { advance(); continue; }
            items.add(item());
            if (!at(Type.EOF)) expect(Type.SEMI, "';' between top-level items");
        }
        return new Program(items);
    }

    private Item item() {
        int line = peek().line();
        if (isDefinitionStart()) {
            String name = advance().text();
            List<String> params = new ArrayList<>();
            while (at(Type.IDENT)) params.add(advance().text());
            expect(Type.EQUALS, "'='");
            return new Def(name, lambdas(params, expr()), line);
        }
        return new Eval(expr(), line);
    }

    private boolean isDefinitionStart() {
        if (!at(Type.IDENT)) return false;
        int k = 1;
        while (peek(k).type() == Type.IDENT) k++;
        return peek(k).type() == Type.EQUALS;
    }

    private static Expr lambdas(List<String> params, Expr body) {
        for (int i = params.size() - 1; i >= 0; i--) body = new Lam(params.get(i), body);
        return body;
    }

    public Expr expr() {
        if (at(Type.LAMBDA)) {
            advance();
            List<String> params = new ArrayList<>();
            params.add(expect(Type.IDENT, "parameter name after lambda").text());
            while (at(Type.IDENT)) params.add(advance().text());
            expect(Type.DOT, "'.' after lambda parameters");
            return lambdas(params, expr());
        }
        if (at(Type.LET)) {
            advance();
            String name = expect(Type.IDENT, "name after 'let'").text();
            List<String> params = new ArrayList<>();
            while (at(Type.IDENT)) params.add(advance().text());
            expect(Type.EQUALS, "'=' in let");
            Expr value = lambdas(params, expr());
            expect(Type.IN, "'in'");
            Expr body = expr();
            // let x = v in b   ==>   (\x. b) v
            return new App(new Lam(name, body), value);
        }
        if (at(Type.IF)) {
            advance();
            Expr c = expr();
            expect(Type.THEN, "'then'");
            Expr t = expr();
            expect(Type.ELSE, "'else'");
            Expr e = expr();
            return new If(c, t, e);
        }
        return cmp();
    }

    private Expr cmp() {
        Expr left = add();
        if (atOp("==", "!=", "<", ">", "<=", ">=")) {
            Builtins.Op op = Builtins.bySymbol(advance().text());
            Expr right = add();
            left = new Prim(op, List.of(left, right));
            if (atOp("==", "!=", "<", ">", "<=", ">="))
                throw error("comparison operators do not chain; use parentheses");
        }
        return left;
    }

    private Expr add() {
        Expr left = mul();
        while (atOp("+", "-", "++")) {
            Builtins.Op op = Builtins.bySymbol(advance().text());
            left = new Prim(op, List.of(left, mul()));
        }
        return left;
    }

    private Expr mul() {
        Expr left = unary();
        while (atOp("*", "/", "%")) {
            Builtins.Op op = Builtins.bySymbol(advance().text());
            left = new Prim(op, List.of(left, unary()));
        }
        return left;
    }

    private Expr unary() {
        if (atOp("-")) {
            advance();
            return new Prim(Builtins.Op.SUB, List.of(new Num(0), unary()));
        }
        return app();
    }

    private boolean startsAtom() {
        Type t = peek().type();
        return t == Type.IDENT || t == Type.NUMBER || t == Type.STRING || t == Type.LPAREN;
    }

    private Expr app() {
        if (!startsAtom()) throw error("expected an expression but found " + describe(peek()));
        Expr left = atom();
        while (true) {
            if (startsAtom()) left = new App(left, atom());
            else if (at(Type.LAMBDA) || at(Type.LET) || at(Type.IF)) return new App(left, expr());
            else return left;
        }
    }

    private Expr atom() {
        Token t = advance();
        switch (t.type()) {
            case IDENT: return new Var(t.text(), t.line());
            case NUMBER: return new Num(t.number());
            case STRING: return new Str(t.text());
            case LPAREN: {
                // operator section such as (+) or (==)
                if (at(Type.OP) && peek(1).type() == Type.RPAREN) {
                    Builtins.Op op = Builtins.bySymbol(advance().text());
                    advance();
                    return etaExpand(op);
                }
                Expr e = expr();
                expect(Type.RPAREN, "')'");
                return e;
            }
            default:
                pos--;
                throw error("expected an expression but found " + describe(t));
        }
    }

    /** Builds  \%1 ... %n. op %1 ... %n  for a built-in (names with '%' cannot clash with user names). */
    static Expr etaExpand(Builtins.Op op) {
        List<Expr> args = new ArrayList<>();
        List<String> params = new ArrayList<>();
        for (int i = 1; i <= op.arity; i++) {
            params.add("%" + i);
            args.add(new Var("%" + i, 0));
        }
        return lambdas(params, new Prim(op, args));
    }
}
