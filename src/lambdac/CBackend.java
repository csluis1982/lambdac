package lambdac;

import java.util.List;

/**
 * Emits a single self-contained C99 file. Expressions are emitted in A-normal form (one
 * temporary per intermediate value) so that evaluation order is left-to-right, exactly as in
 * the NASM back end.
 */
public final class CBackend {
    private final Ir.Program p;
    private final StringBuilder sb = new StringBuilder();
    private int temp = 0;

    private CBackend(Ir.Program p) {
        this.p = p;
    }

    public static String generate(Ir.Program p, String sourceName) {
        return new CBackend(p).emit(sourceName);
    }

    private static final String RUNTIME = """
            #include <stdio.h>
            #include <stdlib.h>
            #include <string.h>
            #include <math.h>
            #include <stdarg.h>

            /* ---------------------------------------------------------------- runtime */

            typedef struct Value Value;
            typedef Value *(*Code)(Value *env, Value *arg);

            enum { T_NUM = 0, T_STR = 1, T_CLO = 2 };

            /* Heap object layout (identical to the NASM back end):
             *   +0 tag   +8 number | char* | code pointer   +16 nfree   +24 free[0..] */
            struct Value {
                long tag;
                union { double num; const char *str; Code code; } u;
                long nfree;
                Value *free[];
            };

            static Value rt_true  = { T_NUM, { .num = 1.0 }, 0 };
            static Value rt_false = { T_NUM, { .num = 0.0 }, 0 };

            static void rt_die(const char *msg, const char *arg) {
                fflush(stdout);
                fprintf(stderr, "runtime error: ");
                fprintf(stderr, msg, arg);
                fprintf(stderr, "\\n");
                exit(1);
            }

            static void *rt_alloc(size_t n) {
                void *p = malloc(n);
                if (!p) rt_die("out of memory%s", "");
                return p;
            }

            static Value *rt_mknum(double d) {
                Value *v = rt_alloc(16);
                v->tag = T_NUM; v->u.num = d;
                return v;
            }

            static Value *rt_mkstr(const char *s) {
                Value *v = rt_alloc(16);
                v->tag = T_STR; v->u.str = s;
                return v;
            }

            static Value *rt_mkclo(Code code, long n, ...) {
                Value *v = rt_alloc(sizeof(Value) + n * sizeof(Value *));
                va_list ap;
                v->tag = T_CLO; v->u.code = code; v->nfree = n;
                va_start(ap, n);
                for (long i = 0; i < n; i++) v->free[i] = va_arg(ap, Value *);
                va_end(ap);
                return v;
            }

            static Value *rt_apply(Value *f, Value *a) {
                if (f->tag != T_CLO) rt_die("cannot apply a non-function%s", "");
                return f->u.code(f, a);
            }

            static Value *rt_global(Value *g, const char *name) {
                if (!g) rt_die("'%s' used before its definition", name);
                return g;
            }

            static int rt_truthy(Value *v) {
                return v->tag != T_NUM || v->u.num != 0.0;
            }

            static double rt_num(Value *v) {
                if (v->tag != T_NUM) rt_die("arithmetic on a non-number%s", "");
                return v->u.num;
            }

            static Value *rt_add(Value *a, Value *b) { return rt_mknum(rt_num(a) + rt_num(b)); }
            static Value *rt_sub(Value *a, Value *b) { return rt_mknum(rt_num(a) - rt_num(b)); }
            static Value *rt_mul(Value *a, Value *b) { return rt_mknum(rt_num(a) * rt_num(b)); }
            static Value *rt_div(Value *a, Value *b) { return rt_mknum(rt_num(a) / rt_num(b)); }
            static Value *rt_mod(Value *a, Value *b) { return rt_mknum(fmod(rt_num(a), rt_num(b))); }

            static Value *rt_bool(int b) { return b ? &rt_true : &rt_false; }
            static Value *rt_lt(Value *a, Value *b) { return rt_bool(rt_num(a) <  rt_num(b)); }
            static Value *rt_gt(Value *a, Value *b) { return rt_bool(rt_num(a) >  rt_num(b)); }
            static Value *rt_le(Value *a, Value *b) { return rt_bool(rt_num(a) <= rt_num(b)); }
            static Value *rt_ge(Value *a, Value *b) { return rt_bool(rt_num(a) >= rt_num(b)); }

            static Value *rt_eq(Value *a, Value *b) {
                if (a->tag != b->tag) return &rt_false;
                if (a->tag == T_NUM) return rt_bool(a->u.num == b->u.num);
                if (a->tag == T_STR) return rt_bool(strcmp(a->u.str, b->u.str) == 0);
                return rt_bool(a == b);
            }
            static Value *rt_neq(Value *a, Value *b) { return rt_eq(a, b) == &rt_true ? &rt_false : &rt_true; }

            static const char *rt_tostr(Value *v) {
                if (v->tag == T_STR) return v->u.str;
                if (v->tag == T_NUM) {
                    char *buf = rt_alloc(32);
                    snprintf(buf, 32, "%.15g", v->u.num);
                    return buf;
                }
                return "<function>";
            }

            static Value *rt_show(Value *v) { return rt_mkstr(rt_tostr(v)); }

            static Value *rt_concat(Value *a, Value *b) {
                const char *x = rt_tostr(a), *y = rt_tostr(b);
                size_t lx = strlen(x);
                char *s = rt_alloc(lx + strlen(y) + 1);
                strcpy(s, x);
                strcpy(s + lx, y);
                return rt_mkstr(s);
            }

            static Value *rt_print(Value *v) {
                puts(rt_tostr(v));
                return v;
            }

            #define ENV(i) (env->free[i])

            """;

    private String emit(String sourceName) {
        sb.append("/* Generated by lambdac from ").append(sourceName).append(" -- target: C99 */\n");
        sb.append(RUNTIME);

        sb.append("/* ---------------------------------------------------------------- constants */\n\n");
        for (int i = 0; i < p.numbers.size(); i++)
            sb.append("static Value K").append(i).append(" = { T_NUM, { .num = ").append(cDouble(p.numbers.get(i))).append(" }, 0 };\n");
        for (int i = 0; i < p.strings.size(); i++)
            sb.append("static Value S").append(i).append(" = { T_STR, { .str = ").append(cString(p.strings.get(i))).append(" }, 0 };\n");
        sb.append('\n');

        sb.append("/* ---------------------------------------------------------------- globals */\n\n");
        for (Ir.Global g : p.globals)
            sb.append("static Value *").append(g.label()).append(" = NULL;   /* ").append(g.name).append(" */\n");
        sb.append('\n');

        sb.append("/* ---------------------------------------------------------------- functions */\n\n");
        for (Ir.Function f : p.functions)
            sb.append("static Value *").append(f.label()).append("(Value *env, Value *arg);\n");
        sb.append('\n');
        // closures with no captured variables are allocated statically
        for (Ir.Function f : p.functions)
            if (f.freeVars.isEmpty())
                sb.append("static Value C_").append(f.label()).append(" = { T_CLO, { .code = ").append(f.label()).append(" }, 0 };\n");
        sb.append('\n');

        for (Ir.Function f : p.functions) {
            sb.append("/* λ").append(f.param);
            if (!f.freeVars.isEmpty()) sb.append("   captures: ").append(String.join(", ", f.freeVars));
            sb.append(" */\n");
            sb.append("static Value *").append(f.label()).append("(Value *env, Value *arg) {\n");
            sb.append("    (void)env; (void)arg;\n");
            temp = 0;
            emitReturn(f.body, 1);
            sb.append("}\n\n");
        }

        sb.append("/* ---------------------------------------------------------------- main */\n\n");
        sb.append("int main(void) {\n");
        sb.append("    Value *env = NULL, *arg = NULL;\n    (void)env; (void)arg;\n");
        temp = 0;
        for (Ir.Step s : p.steps) {
            if (s instanceof Ir.Define d) {
                line(1, "/* " + d.global().name + " = ... */");
                String v = atom(d.value(), 1);
                line(1, d.global().label() + " = " + v + ";");
            } else {
                line(1, "/* evaluate and print */");
                String v = atom(((Ir.Evaluate) s).value(), 1);
                line(1, "rt_print(" + v + ");");
            }
        }
        sb.append("    return 0;\n}\n");
        return sb.toString();
    }

    private void line(int indent, String s) {
        sb.append("    ".repeat(indent)).append(s).append('\n');
    }

    private String fresh() {
        return "t" + (temp++);
    }

    /** Emits statements computing e and returns a C expression (without side effects) for its value. */
    private String atom(Ir.Expr e, int ind) {
        if (e instanceof Ir.NumConst n) return "&K" + n.index();
        if (e instanceof Ir.StrConst s) return "&S" + s.index();
        if (e instanceof Ir.Arg) return "arg";
        if (e instanceof Ir.EnvRef r) return "ENV(" + r.slot() + ")";
        if (e instanceof Ir.GlobalRef g) return "rt_global(" + g.global().label() + ", " + cString(g.global().name) + ")";
        if (e instanceof Ir.MakeClosure m) {
            if (m.captured().isEmpty()) return "&C_" + m.fn().label();
            StringBuilder call = new StringBuilder("rt_mkclo(" + m.fn().label() + ", " + m.captured().size());
            for (Ir.Expr c : m.captured()) call.append(", ").append(atom(c, ind));
            String t = fresh();
            line(ind, "Value *" + t + " = " + call + ");");
            return t;
        }
        if (e instanceof Ir.Apply a) {
            String f = atom(a.fn(), ind);
            String x = atom(a.arg(), ind);
            String t = fresh();
            line(ind, "Value *" + t + " = rt_apply(" + f + ", " + x + ");");
            return t;
        }
        if (e instanceof Ir.PrimCall c) {
            String t = fresh();
            line(ind, "Value *" + t + " = " + primCall(c, ind) + ";");
            return t;
        }
        Ir.IfExpr i = (Ir.IfExpr) e;
        String c = atom(i.cond(), ind);
        String t = fresh();
        line(ind, "Value *" + t + ";");
        line(ind, "if (rt_truthy(" + c + ")) {");
        line(ind + 1, t + " = " + atom(i.then(), ind + 1) + ";");
        line(ind, "} else {");
        line(ind + 1, t + " = " + atom(i.otherwise(), ind + 1) + ";");
        line(ind, "}");
        return t;
    }

    private String primCall(Ir.PrimCall c, int ind) {
        StringBuilder call = new StringBuilder("rt_" + c.op().name + "(");
        List<Ir.Expr> args = c.args();
        String[] vals = new String[args.size()];
        for (int k = 0; k < args.size(); k++) vals[k] = atom(args.get(k), ind);
        call.append(String.join(", ", vals));
        return call.append(')').toString();
    }

    /** Emits statements that return e from the current function (tail position). */
    private void emitReturn(Ir.Expr e, int ind) {
        if (e instanceof Ir.Apply a) {
            String f = atom(a.fn(), ind);
            String x = atom(a.arg(), ind);
            line(ind, "return rt_apply(" + f + ", " + x + ");   /* tail call */");
        } else if (e instanceof Ir.IfExpr i) {
            String c = atom(i.cond(), ind);
            line(ind, "if (rt_truthy(" + c + ")) {");
            emitReturn(i.then(), ind + 1);
            line(ind, "} else {");
            emitReturn(i.otherwise(), ind + 1);
            line(ind, "}");
        } else if (e instanceof Ir.PrimCall c) {
            line(ind, "return " + primCall(c, ind) + ";");
        } else {
            line(ind, "return " + atom(e, ind) + ";");
        }
    }

    private static String cDouble(double d) {
        String s = Double.toString(d);
        return s;
    }

    static String cString(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (byte by : s.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            int c = by & 0xff;
            if (c == '"') b.append("\\\"");
            else if (c == '\\') b.append("\\\\");
            else if (c == '\n') b.append("\\n");
            else if (c == '\t') b.append("\\t");
            else if (c < 32 || c >= 127) b.append(String.format("\\%03o", c));
            else b.append((char) c);
        }
        return b.append('"').toString();
    }
}
