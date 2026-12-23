package lambdac;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lambdac.Ast.*;

/**
 * Resolves names and performs closure conversion / lambda lifting: every lambda becomes a
 * top-level function, and the variables it uses from enclosing lambdas become slots of its
 * closure environment.
 */
public final class ClosureConverter {
    private final Ir.Program out = new Ir.Program();
    private final Map<String, Ir.Global> globals = new HashMap<>();

    /** Lexical scope = the lambda currently being converted plus its enclosing ones. */
    private record Scope(Ir.Function fn, Scope parent) { }

    public static Ir.Program convert(Program prog) {
        return new ClosureConverter().run(prog);
    }

    private Ir.Program run(Program prog) {
        for (Item it : prog.items()) {
            if (it instanceof Def d) {
                if (globals.containsKey(d.name()))
                    throw new CompileError(d.line(), "'" + d.name() + "' is defined twice");
                Ir.Global g = new Ir.Global(out.globals.size(), d.name());
                out.globals.add(g);
                globals.put(d.name(), g);
            }
        }
        for (Item it : prog.items()) {
            if (it instanceof Def d) out.steps.add(new Ir.Define(globals.get(d.name()), convert(d.value(), null, d.name())));
            else out.steps.add(new Ir.Evaluate(convert(((Eval) it).expr(), null, "lambda")));
        }
        return out;
    }

    private Ir.Expr convert(Expr e, Scope s, String hint) {
        if (e instanceof Var v) return variable(v.name(), v.line(), s);
        if (e instanceof Num n) return new Ir.NumConst(out.number(n.value()));
        if (e instanceof Str str) return new Ir.StrConst(out.string(str.value()));
        if (e instanceof Lam l) {
            Ir.Function fn = new Ir.Function(out.functions.size(), hint, l.param());
            out.functions.add(fn);
            fn.body = convert(l.body(), new Scope(fn, s), hint);
            List<Ir.Expr> captured = new ArrayList<>();
            for (String fv : fn.freeVars) captured.add(variable(fv, 0, s));
            return new Ir.MakeClosure(fn, captured);
        }
        if (e instanceof App a) return application(a, s, hint);
        if (e instanceof If i)
            return new Ir.IfExpr(convert(i.cond(), s, hint), convert(i.then(), s, hint), convert(i.otherwise(), s, hint));
        Prim p = (Prim) e;
        List<Ir.Expr> args = new ArrayList<>();
        for (Expr x : p.args()) args.add(convert(x, s, hint));
        return new Ir.PrimCall(p.op(), args);
    }

    /** f a1 ... an — calls of built-ins with enough arguments become direct primitive calls. */
    private Ir.Expr application(App app, Scope s, String hint) {
        List<Expr> args = new ArrayList<>();
        Expr head = app;
        while (head instanceof App a) {
            args.add(0, a.arg());
            head = a.fn();
        }
        if (head instanceof Var v && isBuiltinRef(v.name(), s)) {
            Builtins.Op op = Builtins.byName(v.name());
            if (args.size() >= op.arity) {
                List<Ir.Expr> primArgs = new ArrayList<>();
                for (int i = 0; i < op.arity; i++) primArgs.add(convert(args.get(i), s, hint));
                Ir.Expr result = new Ir.PrimCall(op, primArgs);
                for (int i = op.arity; i < args.size(); i++) result = new Ir.Apply(result, convert(args.get(i), s, hint));
                return result;
            }
        }
        Ir.Expr result = convert(head, s, hint);
        for (Expr arg : args) result = new Ir.Apply(result, convert(arg, s, hint));
        return result;
    }

    private Ir.Expr variable(String name, int line, Scope s) {
        if (s != null) {
            if (name.equals(s.fn().param)) return new Ir.Arg(name);
            int slot = s.fn().freeVars.indexOf(name);
            if (slot >= 0) return new Ir.EnvRef(slot, name);
            if (boundIn(name, s.parent())) {
                s.fn().freeVars.add(name);
                return new Ir.EnvRef(s.fn().freeVars.size() - 1, name);
            }
        }
        Ir.Global g = globals.get(name);
        if (g != null) return new Ir.GlobalRef(g);
        Builtins.Op op = Builtins.byName(name);
        if (op != null) return convert(Parser.etaExpand(op), s, name);
        throw new CompileError(line, "unbound variable '" + name + "'");
    }

    private static boolean boundIn(String name, Scope s) {
        for (; s != null; s = s.parent()) if (name.equals(s.fn().param)) return true;
        return false;
    }

    private boolean isBuiltinRef(String name, Scope s) {
        return !boundIn(name, s) && !globals.containsKey(name) && Builtins.byName(name) != null;
    }
}
