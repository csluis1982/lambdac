package lambdac;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Builds and runs generated programs with the system tools.
 * The commands can be overridden with the environment variables CC and NASM.
 */
public final class Toolchain {
    private Toolchain() { }

    public enum Target { C, NASM }

    public static final String CC = envOr("CC", "gcc");
    public static final String NASM = envOr("NASM", "nasm");

    private static String envOr(String var, String def) {
        String v = System.getenv(var);
        return v == null || v.isBlank() ? def : v;
    }

    /** Output of one external command. */
    public record ProcResult(List<String> command, int exitCode, String stdout, String stderr, long millis, boolean timedOut) {
        public boolean ok() {
            return exitCode == 0 && !timedOut;
        }
    }

    /** Outcome of build + optional run. */
    public record BuildResult(Target target, Path executable, List<ProcResult> steps, ProcResult run) {
        public boolean built() {
            return steps.stream().allMatch(ProcResult::ok);
        }
    }

    public static boolean available(String tool) {
        try {
            Process p = new ProcessBuilder(tool, "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    /** Writes the code into dir and builds dir/name. */
    public static BuildResult build(Target target, String code, Path dir, String name) throws IOException {
        Files.createDirectories(dir);
        Path exe = dir.resolve(name);
        List<ProcResult> steps = new ArrayList<>();
        if (target == Target.C) {
            Path src = dir.resolve(name + ".c");
            Files.writeString(src, code);
            steps.add(exec(dir, 60, null, CC, "-std=c99", "-O2", "-o", exe.toString(), src.toString(), "-lm"));
        } else {
            Path src = dir.resolve(name + ".asm");
            Path obj = dir.resolve(name + ".o");
            Files.writeString(src, code);
            ProcResult as = exec(dir, 60, null, NASM, "-f", "elf64", "-o", obj.toString(), src.toString());
            steps.add(as);
            if (as.ok()) steps.add(exec(dir, 60, null, CC, "-no-pie", "-o", exe.toString(), obj.toString(), "-lm"));
        }
        return new BuildResult(target, exe, steps, null);
    }

    public static BuildResult buildAndRun(Target target, String code, Path dir, String name, int timeoutSec) throws IOException {
        BuildResult b = build(target, code, dir, name);
        if (!b.built()) return b;
        ProcResult run = exec(dir, timeoutSec, null, b.executable().toString());
        return new BuildResult(target, b.executable(), b.steps(), run);
    }

    public static ProcResult exec(Path dir, int timeoutSec, String stdin, String... cmd) throws IOException {
        long t0 = System.nanoTime();
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (dir != null) pb.directory(dir.toFile());
        Process p;
        try {
            p = pb.start();
        } catch (IOException e) {
            return new ProcResult(Arrays.asList(cmd), 127, "", "cannot run '" + cmd[0] + "': " + e.getMessage() + "\n", 0, false);
        }
        if (stdin != null) p.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
        p.getOutputStream().close();
        StreamReader out = new StreamReader(p.getInputStream());
        StreamReader err = new StreamReader(p.getErrorStream());
        out.start();
        err.start();
        boolean timedOut = false;
        try {
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                timedOut = true;
                p.destroyForcibly();
                p.waitFor();
            }
            out.join();
            err.join();
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        return new ProcResult(Arrays.asList(cmd), timedOut ? -1 : p.exitValue(), out.text(), err.text(), ms, timedOut);
    }

    private static final class StreamReader extends Thread {
        private final InputStream in;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        StreamReader(InputStream in) {
            this.in = in;
            setDaemon(true);
        }

        @Override
        public void run() {
            try {
                in.transferTo(buf);
            } catch (IOException ignored) {
                // process ended
            }
        }

        String text() {
            return buf.toString(StandardCharsets.UTF_8);
        }
    }
}
