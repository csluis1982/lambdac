package lambdac;

import java.util.List;

/** Abstract syntax tree produced by the parser. */
public final class Ast {
    private Ast() { }

    public sealed interface Expr permits Var, Num, Str, Lam, App, If, Prim { }

    public record Var(String name, int line) implements Expr { }
    public record Num(double value) implements Expr { }
    public record Str(String value) implements Expr { }
    public record Lam(String param, Expr body) implements Expr { }
    public record App(Expr fn, Expr arg) implements Expr { }
    public record If(Expr cond, Expr then, Expr otherwise) implements Expr { }
    /** A saturated call of a built-in operation (produced by infix operators). */
    public record Prim(Builtins.Op op, List<Expr> args) implements Expr { }

    /** Top-level item: a definition or an expression to evaluate and print. */
    public sealed interface Item permits Def, Eval { }
    public record Def(String name, Expr value, int line) implements Item { }
    public record Eval(Expr expr, int line) implements Item { }

    public record Program(List<Item> items) { }

    // ------------------------------------------------------------------ printing

    /** Fully parenthesised one-line form. */
    public static String show(Expr e) {
        if (e instanceof Var v) return v.name();
        if (e instanceof Num n) return fmtNum(n.value());
        if (e instanceof Str s) return quote(s.value());
        if (e instanceof Lam l) return "(λ" + l.param() + ". " + show(l.body()) + ")";
        if (e instanceof App a) return "(" + show(a.fn()) + " " + show(a.arg()) + ")";
        if (e instanceof If i) return "(if " + show(i.cond()) + " then " + show(i.then()) + " else " + show(i.otherwise()) + ")";
        Prim p = (Prim) e;
        StringBuilder sb = new StringBuilder("(" + p.op().name);
        for (Expr a : p.args()) sb.append(' ').append(show(a));
        return sb.append(')').toString();
    }

    /** Indented tree form. */
    public static String tree(Program prog) {
        StringBuilder sb = new StringBuilder();
        for (Item it : prog.items()) {
            if (it instanceof Def d) {
                sb.append("Def ").append(d.name()).append('\n');
                tree(d.value(), 1, sb);
            } else {
                sb.append("Eval\n");
                tree(((Eval) it).expr(), 1, sb);
            }
        }
        return sb.toString();
    }

    private static void tree(Expr e, int depth, StringBuilder sb) {
        sb.append("  ".repeat(depth));
        if (e instanceof Var v) sb.append("Var ").append(v.name()).append('\n');
        else if (e instanceof Num n) sb.append("Num ").append(fmtNum(n.value())).append('\n');
        else if (e instanceof Str s) sb.append("Str ").append(quote(s.value())).append('\n');
        else if (e instanceof Lam l) { sb.append("Lam ").append(l.param()).append('\n'); tree(l.body(), depth + 1, sb); }
        else if (e instanceof App a) { sb.append("App\n"); tree(a.fn(), depth + 1, sb); tree(a.arg(), depth + 1, sb); }
        else if (e instanceof If i) {
            sb.append("If\n");
            tree(i.cond(), depth + 1, sb);
            tree(i.then(), depth + 1, sb);
            tree(i.otherwise(), depth + 1, sb);
        } else {
            Prim p = (Prim) e;
            sb.append("Prim ").append(p.op().name).append('\n');
            for (Expr a : p.args()) tree(a, depth + 1, sb);
        }
    }

    static String fmtNum(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return Double.toString(d);
    }

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }
}
