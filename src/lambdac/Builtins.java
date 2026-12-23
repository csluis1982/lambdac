package lambdac;

import java.util.HashMap;
import java.util.Map;

/** Built-in primitive operations. Each one is called through a runtime routine named rt_&lt;name&gt;. */
public final class Builtins {
    private Builtins() { }

    public enum Op {
        ADD("add", 2, "+"), SUB("sub", 2, "-"), MUL("mul", 2, "*"), DIV("div", 2, "/"), MOD("mod", 2, "%"),
        EQ("eq", 2, "=="), NEQ("neq", 2, "!="), LT("lt", 2, "<"), GT("gt", 2, ">"), LE("le", 2, "<="), GE("ge", 2, ">="),
        CONCAT("concat", 2, "++"),
        SHOW("show", 1, null),
        PRINT("print", 1, null);

        public final String name;
        public final int arity;
        public final String symbol;

        Op(String name, int arity, String symbol) {
            this.name = name;
            this.arity = arity;
            this.symbol = symbol;
        }
    }

    private static final Map<String, Op> BY_NAME = new HashMap<>();
    private static final Map<String, Op> BY_SYMBOL = new HashMap<>();

    static {
        for (Op op : Op.values()) {
            BY_NAME.put(op.name, op);
            if (op.symbol != null) BY_SYMBOL.put(op.symbol, op);
        }
    }

    /** Built-in referred to by an identifier such as {@code add}, or null. */
    public static Op byName(String name) {
        return BY_NAME.get(name);
    }

    /** Built-in for an infix operator symbol such as {@code +}, or null. */
    public static Op bySymbol(String sym) {
        return BY_SYMBOL.get(sym);
    }
}
