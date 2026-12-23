package lambdac;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Command-line entry point. With no arguments (and a display available) the GUI starts. */
public final class Main {
    private Main() { }

    private static final String USAGE = """
            lambdac - lambda calculus compiler (targets: C and NASM x86-64)

            Usage: lambdac [options] [file.lmb | -]

              -e <source>          compile the source given on the command line
              -T, --target <t>     c | nasm | all            (default: c)
              -o <path>            write generated code to <path>
                                   (with --target all: <path>.c and <path>.asm)
              -b, --build          also build an executable (named after -o or the input file)
              -r, --run            build in a temporary directory and run the program
              --timeout <sec>      time limit for --run (default 10)
              --keep               keep the temporary build directory of --run
              --tokens             print the tokens and stop
              --ast                print the syntax tree and stop
              --ir                 print the closure-converted IR and stop
              --gui                open the graphical interface (also the default with no arguments)
              -h, --help           show this help

            Without -o, -b or -r the generated code is printed to standard output.
            Environment: CC (default gcc) and NASM (default nasm) select the build tools.

            Examples:
              lambdac examples/factorial.lmb                 # print C code
              lambdac -T nasm -o fact examples/factorial.lmb # write fact.asm
              lambdac -T all -r examples/church.lmb          # run both back ends
              lambdac -e '(\\x. x * x) 7' -r
            """;

    public static void main(String[] args) {
        if (args.length == 0 || (args.length == 1 && args[0].equals("--gui"))) {
            if (GraphicsEnvironment.isHeadless()) {
                System.err.println("No display available; showing command-line help instead.\n");
                System.out.print(USAGE);
                System.exit(args.length == 0 ? 0 : 2);
            }
            lambdac.gui.MainWindow.open(null);
            return;
        }
        System.exit(run(args));
    }

    static int run(String[] args) {
        System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        String inline = null, file = null, out = null, target = "c";
        boolean build = false, runIt = false, keep = false, tokens = false, ast = false, ir = false, gui = false;
        int timeout = 10;

        try {
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                switch (a) {
                    case "-e" -> inline = need(args, ++i, a);
                    case "-T", "--target" -> target = need(args, ++i, a).toLowerCase();
                    case "-o" -> out = need(args, ++i, a);
                    case "-b", "--build" -> build = true;
                    case "-r", "--run" -> runIt = true;
                    case "--timeout" -> timeout = Integer.parseInt(need(args, ++i, a));
                    case "--keep" -> keep = true;
                    case "--tokens" -> tokens = true;
                    case "--ast" -> ast = true;
                    case "--ir" -> ir = true;
                    case "--gui" -> gui = true;
                    case "-h", "--help" -> { System.out.print(USAGE); return 0; }
                    default -> {
                        if (a.startsWith("-") && !a.equals("-")) throw new IllegalArgumentException("unknown option " + a);
                        if (file != null) throw new IllegalArgumentException("only one input file is allowed");
                        file = a;
                    }
                }
            }
            if (!List.of("c", "nasm", "all").contains(target))
                throw new IllegalArgumentException("--target must be c, nasm or all");
            if (inline == null && file == null && !gui) throw new IllegalArgumentException("no input (give a file, '-' or -e)");
        } catch (IllegalArgumentException e) {
            System.err.println("lambdac: " + e.getMessage());
            System.err.println("Try 'lambdac --help'.");
            return 2;
        }

        String source;
        String name;
        try {
            if (inline != null) { source = inline; name = "<command line>"; }
            else if (file == null) { source = ""; name = "untitled.lmb"; }
            else if (file.equals("-")) { source = new String(System.in.readAllBytes(), StandardCharsets.UTF_8); name = "<stdin>"; }
            else { source = Files.readString(Path.of(file)); name = Path.of(file).getFileName().toString(); }
        } catch (IOException e) {
            System.err.println("lambdac: cannot read " + file + ": " + e.getMessage());
            return 1;
        }

        if (gui) {
            if (GraphicsEnvironment.isHeadless()) { System.err.println("lambdac: no display available for --gui"); return 1; }
            lambdac.gui.MainWindow.open(file != null && !file.equals("-") ? Path.of(file) : null);
            return 0;
        }

        Compiler.Result res;
        try {
            if (tokens) {
                for (Token t : Lexer.tokenize(source)) System.out.println(t);
                return 0;
            }
            res = Compiler.compile(source, name);
        } catch (CompileError e) {
            System.err.println(name + ": " + e);
            return 1;
        }
        if (ast) { System.out.print(res.astDump()); return 0; }
        if (ir) { System.out.print(res.irDump()); return 0; }

        List<Toolchain.Target> targets = new ArrayList<>();
        if (!target.equals("nasm")) targets.add(Toolchain.Target.C);
        if (!target.equals("c")) targets.add(Toolchain.Target.NASM);

        try {
            // write generated code
            if (out != null) {
                for (Toolchain.Target t : targets) {
                    Path p = Path.of(targets.size() > 1 || !hasExt(out) ? out + ext(t) : out);
                    Files.writeString(p, code(res, t));
                    System.err.println("wrote " + p);
                }
            } else if (!build && !runIt) {
                for (Toolchain.Target t : targets) {
                    if (targets.size() > 1) System.out.println("// ===== " + t + " =====");
                    System.out.print(code(res, t));
                }
            }

            // build an executable next to the output
            if (build) {
                String base = out != null ? stripExt(out) : (file != null && !file.equals("-") ? stripExt(file) : "a");
                Path absBase = Path.of(base).toAbsolutePath();
                for (Toolchain.Target t : targets) {
                    String exeName = absBase.getFileName() + (targets.size() > 1 ? "_" + t.name().toLowerCase() : "");
                    Path dir = Files.createTempDirectory("lambdac");
                    Toolchain.BuildResult b = Toolchain.build(t, code(res, t), dir, exeName);
                    if (!reportBuild(b)) return 1;
                    Path dest = absBase.resolveSibling(exeName);
                    Files.copy(b.executable(), dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    dest.toFile().setExecutable(true);
                    System.err.println("built " + dest);
                }
            }

            // build and run
            if (runIt) {
                int status = 0;
                for (Toolchain.Target t : targets) {
                    Path dir = Files.createTempDirectory("lambdac-run");
                    Toolchain.BuildResult b = Toolchain.buildAndRun(t, code(res, t), dir, "prog", timeout);
                    if (targets.size() > 1) System.out.println("===== " + t + " =====");
                    if (!reportBuild(b)) return 1;
                    Toolchain.ProcResult r = b.run();
                    System.out.print(r.stdout());
                    System.out.flush();
                    System.err.print(r.stderr());
                    if (r.timedOut()) System.err.println("lambdac: program timed out after " + timeout + " s");
                    status = r.timedOut() ? 124 : r.exitCode();
                    if (keep) System.err.println("build directory: " + dir);
                    else deleteTree(dir);
                }
                return status;
            }
        } catch (IOException e) {
            System.err.println("lambdac: " + e.getMessage());
            return 1;
        }
        return 0;
    }

    private static boolean reportBuild(Toolchain.BuildResult b) {
        for (Toolchain.ProcResult s : b.steps()) {
            if (!s.ok()) {
                System.err.println("lambdac: build step failed: " + String.join(" ", s.command()));
                System.err.print(s.stdout());
                System.err.print(s.stderr());
                return false;
            }
        }
        return true;
    }

    static String code(Compiler.Result r, Toolchain.Target t) {
        return t == Toolchain.Target.C ? r.c() : r.nasm();
    }

    private static String ext(Toolchain.Target t) {
        return t == Toolchain.Target.C ? ".c" : ".asm";
    }

    private static boolean hasExt(String p) {
        String f = Path.of(p).getFileName().toString();
        return f.contains(".");
    }

    private static String stripExt(String p) {
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        int dot = p.lastIndexOf('.');
        return dot > slash ? p.substring(0, dot) : p;
    }

    private static String need(String[] args, int i, String opt) {
        if (i >= args.length) throw new IllegalArgumentException(opt + " needs an argument");
        return args[i];
    }

    static void deleteTree(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // best effort
        }
    }
}
