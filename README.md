# lambdac — lambda calculus compiler (Java → C and NASM)

`lambdac` compiles lambda calculus programs to **C** and to **NASM x86-64 assembly**. It has a
command-line interface and a Swing GUI. Both show the generated code, and both can build the
program with `gcc` / `nasm` and run it.

## Requirements

- JDK 17 or newer (`javac`, `java`, `jar`)
- `gcc` to run the C target, plus `nasm` to run the NASM target
- Linux x86-64 for the NASM target. The output is ELF64 System V code, linked with gcc against libc.

## Build and run

```sh
sh build.sh                # builds lambdac.jar (the other scripts do this if it is missing)
sh lambdac                 # no arguments opens the GUI   (or: java -jar lambdac.jar)
sh test.sh                 # every example, both back ends, outputs compared
```

## Command line

```
lambdac [options] [file.lmb | -]

  -e <source>          compile source given on the command line
  -T, --target <t>     c | nasm | all            (default: c)
  -o <path>            write generated code (with --target all: <path>.c and <path>.asm)
  -b, --build          also build an executable
  -r, --run            build in a temporary directory and run
  --timeout <sec>      time limit for --run (default 10)
  --keep               keep the temporary build directory
  --tokens | --ast | --ir   print an intermediate stage and stop
  --gui                open the GUI
```

Examples:

```sh
./lambdac examples/factorial.lmb                    # print the C code
./lambdac -T nasm -o fact examples/factorial.lmb    # write fact.asm
./lambdac -T all -r examples/church.lmb             # run both versions
./lambdac -T all -o prog -b examples/strings.lmb    # prog.c, prog.asm, prog_c, prog_nasm
./lambdac -e '(\x. x * x) 7' -r
```

To build the generated files by hand:

```sh
gcc -std=c99 -O2 prog.c -o prog -lm
nasm -f elf64 prog.asm -o prog.o && gcc -no-pie prog.o -o prog -lm
```

## GUI

- **Left:** the source editor, with line numbers. Errors are highlighted and the code recompiles as you type.
- **Right:** tabs for the generated **C** and **NASM**, plus the **Tokens**, **AST** and closure-converted **IR**.
- **Bottom:** the build and run console.
- **Shortcuts:** Ctrl+Enter compiles. F5 runs the C version, F6 runs the NASM version, and F7 runs both and checks that their output is identical.
- **Menus:** the File menu opens and saves programs and saves the generated `.c` / `.asm`. The Examples menu loads the bundled examples.

## Language

```
-- comment          # also a comment
square = \x. x * x;                 -- definition
fact n = if n <= 1 then 1 else n * fact (n - 1);   -- recursive definition
compose = λf g x. f (g x);          -- several parameters, λ or \ ; '->' also works for '.'

square 12;                          -- each top-level expression is evaluated and printed
let a = 5 in a * a;
"lambda" ++ " " ++ show 3.14
```

- Top-level items are separated by `;`.
- Values are 64-bit floats, strings and closures.
- `if` treats `0` as false and every other value as true. Comparisons return `1` or `0`.
- **Operators** (lowest to highest precedence): `== != < > <= >=`, then `+ - ++`, then `* / %`, then unary `-`, then application.
- **Built-in functions:** `add sub mul div mod eq neq lt gt le ge concat show print`. Partial application works, e.g. `(+) 1` or `add 1`.
- **Evaluation order:** call-by-value, left to right. For anonymous recursion use the Z combinator (see `examples/combinators.lmb`).

## How it works

```
source ─ Lexer ─ Parser ─ AST ─ ClosureConverter ─ IR ─┬─ CBackend    → prog.c
                                                       └─ NasmBackend → prog.asm
```

| File | Role |
|---|---|
| `Lexer.java`, `Parser.java` | Tokens and recursive-descent parser. Sugar such as `let`, multi-parameter lambdas and definitions is expanded here. |
| `ClosureConverter.java` | Resolves names. Every lambda becomes a top-level function `(env, arg)`, and its free variables become slots of the closure object (closure conversion and lambda lifting). Saturated built-in calls become primitive calls. |
| `CBackend.java` | One self-contained C99 file. The output is in A-normal form so evaluation order is fixed, and tail calls are `return rt_apply(...)`. |
| `NasmBackend.java` | Stack machine on the hardware stack. Tail calls become `jmp`, so tail-recursive loops use constant stack. Includes a small runtime written in assembly: bump allocator, arithmetic, strings, printing. |
| `Toolchain.java` | Runs gcc / nasm and the produced program. Set the `CC` and `NASM` environment variables to use other commands. |
| `gui/MainWindow.java` | Swing interface. |

Both back ends use the same heap layout: `[tag][number | char* | code][nfree][captured…]`. Memory
is never freed, which is fine for short programs.

## License

MIT. See [LICENSE](LICENSE).
