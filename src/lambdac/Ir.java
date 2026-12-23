package lambdac;

import java.util.ArrayList;
import java.util.List;

/**
 * Closure-converted intermediate representation shared by both back ends.
 *
 * Every lambda becomes a top-level {@link Function} taking (env, arg), where env is the
 * closure object holding the captured free variables.
 */
public final class Ir {
    private Ir() { }

    public sealed interface Expr permits NumConst, StrConst, Arg, EnvRef, GlobalRef, MakeClosure, Apply, PrimCall, IfExpr { }

    /** Numeric literal; index into {@link Program#numbers}. */
    public record NumConst(int index) implements Expr { }
    /** String literal; index into {@link Program#strings}. */
    public record StrConst(int index) implements Expr { }
    /** The current function's parameter. */
    public record Arg(String name) implements Expr { }
    /** Captured variable number {@code slot} of the current closure. */
    public record EnvRef(int slot, String name) implements Expr { }
    /** Top-level definition. */
    public record GlobalRef(Global global) implements Expr { }
    /** Allocate a closure for {@code fn} capturing the given values (in slot order). */
    public record MakeClosure(Function fn, List<Expr> captured) implements Expr { }
    public record Apply(Expr fn, Expr arg) implements Expr { }
    public record PrimCall(Builtins.Op op, List<Expr> args) implements Expr { }
    public record IfExpr(Expr cond, Expr then, Expr otherwise) implements Expr { }

    public static final class Function {
        public final int id;
        public final String hint;      // a readable name (definition name or "lambda")
        public final String param;
        public final List<String> freeVars = new ArrayList<>();
        public Expr body;

        Function(int id, String hint, String param) {
            this.id = id;
            this.hint = hint;
            this.param = param;
        }

        /** Label/identifier used in generated code, e.g. fn3_fact. */
        public String label() {
            return "fn" + id + "_" + Names.sanitize(hint);
        }
    }

    public static final class Global {
        public final int id;
        public final String name;

        Global(int id, String name) {
            this.id = id;
            this.name = name;
        }

        public String label() {
            return "G" + id + "_" + Names.sanitize(name);
        }
    }

    /** One top-level step of the program, executed in order. */
    public sealed interface Step permits Define, Evaluate { }
    public record Define(Global global, Expr value) implements Step { }
    public record Evaluate(Expr value) implements Step { }

    public static final class Program {
        public final List<Function> functions = new ArrayList<>();
        public final List<Global> globals = new ArrayList<>();
        public final List<Step> steps = new ArrayList<>();
        public final List<Double> numbers = new ArrayList<>();
        public final List<String> strings = new ArrayList<>();

        int number(double d) {
            for (int i = 0; i < numbers.size(); i++)
                if (Double.compare(numbers.get(i), d) == 0) return i;
            numbers.add(d);
            return numbers.size() - 1;
        }

        int string(String s) {
            int i = strings.indexOf(s);
            if (i >= 0) return i;
            strings.add(s);
            return strings.size() - 1;
        }
    }

    // ------------------------------------------------------------------ printing

    public static String dump(Program p) {
        StringBuilder sb = new StringBuilder();
        for (Function f : p.functions) {
            sb.append(f.label()).append("(env").append(f.freeVars.isEmpty() ? "" : " " + f.freeVars)
              .append(", ").append(f.param).append(") =\n    ").append(show(p, f.body)).append("\n\n");
        }
        sb.append("main =\n");
        for (Step s : p.steps) {
            if (s instanceof Define d) sb.append("    ").append(d.global().name).append(" := ").append(show(p, d.value())).append('\n');
            else sb.append("    print ").append(show(p, ((Evaluate) s).value())).append('\n');
        }
        return sb.toString();
    }

    public static String show(Program p, Expr e) {
        if (e instanceof NumConst n) return Ast.fmtNum(p.numbers.get(n.index()));
        if (e instanceof StrConst s) return Ast.quote(p.strings.get(s.index()));
        if (e instanceof Arg a) return a.name();
        if (e instanceof EnvRef r) return "env[" + r.slot() + ":" + r.name() + "]";
        if (e instanceof GlobalRef g) return "@" + g.global().name;
        if (e instanceof MakeClosure m) {
            StringBuilder sb = new StringBuilder("closure(" + m.fn().label());
            for (Expr c : m.captured()) sb.append(", ").append(show(p, c));
            return sb.append(')').toString();
        }
        if (e instanceof Apply a) return "apply(" + show(p, a.fn()) + ", " + show(p, a.arg()) + ")";
        if (e instanceof PrimCall c) {
            StringBuilder sb = new StringBuilder(c.op().name + "(");
            for (int i = 0; i < c.args().size(); i++) sb.append(i > 0 ? ", " : "").append(show(p, c.args().get(i)));
            return sb.append(')').toString();
        }
        IfExpr i = (IfExpr) e;
        return "if " + show(p, i.cond()) + " then " + show(p, i.then()) + " else " + show(p, i.otherwise());
    }
}
