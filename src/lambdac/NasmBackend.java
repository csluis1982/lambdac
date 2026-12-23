package lambdac;

import java.nio.charset.StandardCharsets;

/**
 * Emits NASM assembly for Linux x86-64 (System V ABI). The output is linked with gcc so that
 * the small runtime can use a few libc routines (puts, snprintf, strcmp, ...).
 *
 * Code generation is a stack machine on the hardware stack: every expression pushes exactly
 * one value pointer. Inside a compiled lambda, [rbp-8] holds the closure (env) and [rbp-16]
 * the argument. Calls in tail position become jumps, so tail recursion runs in constant
 * stack space.
 *
 * Calling convention of compiled lambdas:  rdi = closure, rsi = argument, result in rax.
 */
public final class NasmBackend {
    private final Ir.Program p;
    private final StringBuilder sb = new StringBuilder();
    private int label = 0;

    private NasmBackend(Ir.Program p) {
        this.p = p;
    }

    public static String generate(Ir.Program p, String sourceName) {
        return new NasmBackend(p).emit(sourceName);
    }

    private static final String RUNTIME = """
            ; ============================================================== runtime
            ; Heap object layout (8-byte words):
            ;   [obj+0]  tag: 0 = number, 1 = string, 2 = closure
            ;   [obj+8]  double | char* | code pointer
            ;   [obj+16] number of captured variables (closures)
            ;   [obj+24] captured variables...

            extern puts, dprintf, exit, snprintf, strlen, strcpy, strcmp, fmod

            %define HEAP_SIZE (256*1024*1024)

            ; call a libc function with the stack aligned to 16 bytes (r12 is callee-saved)
            %macro CCALL 1
                push r12
                mov r12, rsp
                and rsp, -16
                call %1 wrt ..plt
                mov rsp, r12
                pop r12
            %endmacro

            section .bss
                alignb 16
            rt_heap:     resb HEAP_SIZE
            rt_heap_end:

            section .data
                align 8
            rt_hp:       dq rt_heap
            rt_true:     dq 0, 0x3FF0000000000000      ; number 1.0
            rt_false:    dq 0, 0                       ; number 0.0
            fmt_num:     db "%.15g", 0
            str_fn:      db "<function>", 0
            msg_notfn:   db "runtime error: cannot apply a non-function", 10, 0
            msg_num:     db "runtime error: arithmetic on a non-number", 10, 0
            msg_oom:     db "runtime error: out of memory", 10, 0
            msg_uninit:  db "runtime error: '%s' used before its definition", 10, 0

            section .text

            ; ---- errors (never return)
            rt_err_notfn:
                lea rdi, [rel msg_notfn]
                jmp rt_die
            rt_err_num:
                lea rdi, [rel msg_num]
                jmp rt_die
            rt_err_oom:
                lea rdi, [rel msg_oom]
                jmp rt_die
            rt_err_uninit:                  ; rdi = name of the global
                mov rdx, rdi
                lea rsi, [rel msg_uninit]
                mov edi, 2
                jmp rt_die2
            rt_die:                         ; rdi = message
                mov rsi, rdi
                mov edi, 2
            rt_die2:
                and rsp, -16
                xor eax, eax
                call dprintf wrt ..plt
                mov edi, 1
                call exit wrt ..plt

            ; ---- rt_alloc: rdi = bytes -> rax = pointer   (bump allocator; clobbers rcx, rdi)
            rt_alloc:
                mov rax, [rel rt_hp]
                add rdi, 7
                and rdi, -8
                add rdi, rax
                lea rcx, [rel rt_heap_end]
                cmp rdi, rcx
                ja rt_err_oom
                mov [rel rt_hp], rdi
                ret

            ; ---- rt_mknum: xmm0 = value -> rax = number object
            rt_mknum:
                mov edi, 16
                call rt_alloc
                mov qword [rax], 0
                movsd [rax+8], xmm0
                ret

            ; ---- rt_mkstr: rdi = char* -> rax = string object
            rt_mkstr:
                push rdi
                mov edi, 16
                call rt_alloc
                pop rdi
                mov qword [rax], 1
                mov [rax+8], rdi
                ret

            ; ---- rt_truthy: rdi = value -> eax = 0 (number 0) or 1 (anything else)
            rt_truthy:
                cmp qword [rdi], 0
                jne .yes
                movsd xmm0, [rdi+8]
                xorpd xmm1, xmm1
                ucomisd xmm0, xmm1
                jne .yes
                jp .yes
                xor eax, eax
                ret
            .yes:
                mov eax, 1
                ret

            ; ---- arithmetic: rdi = a, rsi = b -> rax
            %macro CHECK_NUMS 0
                cmp qword [rdi], 0
                jne rt_err_num
                cmp qword [rsi], 0
                jne rt_err_num
            %endmacro

            rt_add:
                CHECK_NUMS
                movsd xmm0, [rdi+8]
                addsd xmm0, [rsi+8]
                jmp rt_mknum
            rt_sub:
                CHECK_NUMS
                movsd xmm0, [rdi+8]
                subsd xmm0, [rsi+8]
                jmp rt_mknum
            rt_mul:
                CHECK_NUMS
                movsd xmm0, [rdi+8]
                mulsd xmm0, [rsi+8]
                jmp rt_mknum
            rt_div:
                CHECK_NUMS
                movsd xmm0, [rdi+8]
                divsd xmm0, [rsi+8]
                jmp rt_mknum
            rt_mod:
                CHECK_NUMS
                movsd xmm0, [rdi+8]
                movsd xmm1, [rsi+8]
                CCALL fmod
                jmp rt_mknum

            ; ---- comparisons -> rt_true / rt_false
            %macro COMPARE 1
                CHECK_NUMS
                movsd xmm0, [rdi+8]
                ucomisd xmm0, [rsi+8]
                lea rax, [rel rt_false]
                lea rcx, [rel rt_true]
                %1 rax, rcx
                ret
            %endmacro

            rt_lt:  COMPARE cmovb
            rt_gt:  COMPARE cmova
            rt_le:  COMPARE cmovbe
            rt_ge:  COMPARE cmovae

            rt_eq:
                mov rax, [rdi]
                cmp rax, [rsi]
                jne .false
                cmp rax, 0
                je .num
                cmp rax, 1
                je .str
                cmp rdi, rsi
                je .true
                jmp .false
            .num:
                movsd xmm0, [rdi+8]
                ucomisd xmm0, [rsi+8]
                jp .false
                jne .false
                jmp .true
            .str:
                mov rdi, [rdi+8]
                mov rsi, [rsi+8]
                CCALL strcmp
                test eax, eax
                jne .false
            .true:
                lea rax, [rel rt_true]
                ret
            .false:
                lea rax, [rel rt_false]
                ret

            rt_neq:
                call rt_eq
                lea rcx, [rel rt_true]
                cmp rax, rcx
                lea rax, [rel rt_true]
                lea rcx, [rel rt_false]
                cmove rax, rcx
                ret

            ; ---- rt_tostr: rdi = value -> rax = char*
            rt_tostr:
                cmp qword [rdi], 1
                jne .notstr
                mov rax, [rdi+8]
                ret
            .notstr:
                cmp qword [rdi], 0
                jne .fn
                push rbx
                movsd xmm0, [rdi+8]
                mov edi, 32
                call rt_alloc
                mov rbx, rax
                mov rdi, rax
                mov esi, 32
                lea rdx, [rel fmt_num]
                mov eax, 1
                CCALL snprintf
                mov rax, rbx
                pop rbx
                ret
            .fn:
                lea rax, [rel str_fn]
                ret

            ; ---- rt_show: rdi = value -> string object
            rt_show:
                call rt_tostr
                mov rdi, rax
                jmp rt_mkstr

            ; ---- rt_concat: rdi = a, rsi = b -> string object (numbers are converted)
            rt_concat:
                push rbx
                push r13
                push r14
                mov r13, rsi
                call rt_tostr
                mov rbx, rax                ; rbx = first string
                mov rdi, r13
                call rt_tostr
                mov r13, rax                ; r13 = second string
                mov rdi, rbx
                CCALL strlen
                mov r14, rax
                mov rdi, r13
                CCALL strlen
                lea rdi, [r14+rax+1]
                call rt_alloc
                mov r14, rax                ; r14 = result buffer
                mov rdi, rax
                mov rsi, rbx
                CCALL strcpy
                mov rdi, r14
                CCALL strlen
                lea rdi, [r14+rax]
                mov rsi, r13
                CCALL strcpy
                mov rdi, r14
                pop r14
                pop r13
                pop rbx
                jmp rt_mkstr

            ; ---- rt_print: rdi = value -> rax = same value (prints it and a newline)
            rt_print:
                push rbx
                mov rbx, rdi
                call rt_tostr
                mov rdi, rax
                CCALL puts
                mov rax, rbx
                pop rbx
                ret

            """;

    private String emit(String sourceName) {
        sb.append("; Generated by lambdac from ").append(sourceName).append(" -- target: NASM x86-64 Linux\n");
        sb.append(";   nasm -f elf64 prog.asm -o prog.o && gcc -no-pie prog.o -o prog -lm\n\n");
        sb.append("default rel\n\n");
        sb.append(RUNTIME);
        int programStart = sb.length();

        // ------------------------------------------------------------ data
        sb.append("; ============================================================== program data\n");
        sb.append("section .data\n    align 8\n");
        for (int i = 0; i < p.numbers.size(); i++) {
            double d = p.numbers.get(i);
            sb.append(String.format("NUM%d:  dq 0, 0x%016X   ; %s%n", i, Double.doubleToRawLongBits(d), Ast.fmtNum(d)));
        }
        for (int i = 0; i < p.strings.size(); i++)
            sb.append("STR").append(i).append(":  dq 1, STR").append(i).append("_data\n");
        for (Ir.Function f : p.functions)
            if (f.freeVars.isEmpty())
                sb.append("C_").append(f.label()).append(":  dq 2, ").append(f.label()).append(", 0   ; static closure\n");
        for (Ir.Global g : p.globals)
            sb.append(g.label()).append(":  dq 0   ; global ").append(g.name).append('\n');
        for (int i = 0; i < p.strings.size(); i++)
            sb.append("STR").append(i).append("_data:  db ").append(bytes(p.strings.get(i))).append('\n');
        for (Ir.Global g : p.globals)
            sb.append("N_").append(g.label()).append(":  db ").append(bytes(g.name)).append('\n');
        sb.append('\n');

        // ------------------------------------------------------------ functions
        sb.append("; ============================================================== compiled lambdas\n");
        sb.append("section .text\n\n");
        for (Ir.Function f : p.functions) {
            sb.append("; λ").append(f.param);
            if (!f.freeVars.isEmpty()) sb.append("   captures: ").append(String.join(", ", f.freeVars));
            sb.append('\n');
            sb.append(f.label()).append(":\n");
            ins("push rbp");
            ins("mov rbp, rsp");
            ins("push rdi", "[rbp-8]  = closure (env)");
            ins("push rsi", "[rbp-16] = argument " + f.param);
            emitTail(f.body);
            sb.append('\n');
        }

        // ------------------------------------------------------------ main
        sb.append("; ============================================================== main\n");
        sb.append("global main\nmain:\n");
        ins("push rbp");
        ins("mov rbp, rsp");
        ins("sub rsp, 16", "no env / argument at top level");
        for (Ir.Step s : p.steps) {
            if (s instanceof Ir.Define d) {
                sb.append("    ; ").append(d.global().name).append(" = ...\n");
                emit(d.value());
                ins("pop rax");
                ins("mov [" + d.global().label() + "], rax");
            } else {
                sb.append("    ; evaluate and print\n");
                emit(((Ir.Evaluate) s).value());
                ins("pop rdi");
                ins("call rt_print");
            }
        }
        ins("xor eax, eax");
        ins("leave");
        ins("ret");
        sb.append("\nsection .note.GNU-stack noalloc noexec nowrite progbits\n");
        return sb.substring(0, programStart) + peephole(sb.substring(programStart));
    }

    /** Replaces an adjacent "push X / pop Y" pair by "mov Y, X" (or nothing when X == Y). */
    static String peephole(String code) {
        String[] lines = code.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String a = lines[i].trim(), b = i + 1 < lines.length ? lines[i + 1].trim() : "";
            if (a.startsWith("push ") && b.startsWith("pop ")) {
                String src = operand(a, "push "), dst = operand(b, "pop ");
                String comment = a.contains(";") ? a.substring(a.indexOf(';') + 1).trim() : "";
                if (!src.equals(dst)) {
                    String ins = "mov " + dst + ", " + src;
                    out.append("    ").append(comment.isEmpty() ? ins : String.format("%-28s; %s", ins, comment)).append('\n');
                }
                i++;
                continue;
            }
            out.append(lines[i]);
            if (i < lines.length - 1) out.append('\n');
        }
        return out.toString();
    }

    private static String operand(String line, String mnemonic) {
        String s = line.substring(mnemonic.length());
        int c = s.indexOf(';');
        return (c >= 0 ? s.substring(0, c) : s).trim();
    }

    private void ins(String s) {
        sb.append("    ").append(s).append('\n');
    }

    private void ins(String s, String comment) {
        sb.append("    ").append(String.format("%-28s; %s", s, comment)).append('\n');
    }

    private String newLabel() {
        return ".L" + (label++);
    }

    /** Emits code that pushes the value of e. */
    private void emit(Ir.Expr e) {
        if (e instanceof Ir.NumConst n) {
            ins("lea rax, [NUM" + n.index() + "]", Ast.fmtNum(p.numbers.get(n.index())));
            ins("push rax");
        } else if (e instanceof Ir.StrConst s) {
            ins("lea rax, [STR" + s.index() + "]", Ast.quote(p.strings.get(s.index())));
            ins("push rax");
        } else if (e instanceof Ir.Arg a) {
            ins("push qword [rbp-16]", a.name());
        } else if (e instanceof Ir.EnvRef r) {
            ins("mov rax, [rbp-8]");
            ins("push qword [rax+" + (24 + 8 * r.slot()) + "]", r.name());
        } else if (e instanceof Ir.GlobalRef g) {
            String ok = newLabel();
            ins("mov rax, [" + g.global().label() + "]", g.global().name);
            ins("test rax, rax");
            ins("jnz " + ok);
            ins("lea rdi, [N_" + g.global().label() + "]");
            ins("jmp rt_err_uninit");
            sb.append(ok).append(":\n");
            ins("push rax");
        } else if (e instanceof Ir.MakeClosure m) {
            int n = m.captured().size();
            if (n == 0) {
                ins("lea rax, [C_" + m.fn().label() + "]");
                ins("push rax");
                return;
            }
            for (Ir.Expr c : m.captured()) emit(c);
            ins("mov edi, " + (24 + 8 * n), "closure for " + m.fn().label());
            ins("call rt_alloc");
            ins("mov qword [rax], 2");
            ins("lea rcx, [" + m.fn().label() + "]");
            ins("mov [rax+8], rcx");
            ins("mov qword [rax+16], " + n);
            for (int k = n - 1; k >= 0; k--) {
                ins("pop rcx");
                ins("mov [rax+" + (24 + 8 * k) + "], rcx", m.fn().freeVars.get(k));
            }
            ins("push rax");
        } else if (e instanceof Ir.Apply a) {
            emit(a.fn());
            emit(a.arg());
            ins("pop rsi", "argument");
            ins("pop rdi", "closure");
            ins("cmp qword [rdi], 2");
            ins("jne rt_err_notfn");
            ins("call qword [rdi+8]");
            ins("push rax");
        } else if (e instanceof Ir.PrimCall c) {
            emitPrim(c);
            ins("push rax");
        } else {
            Ir.IfExpr i = (Ir.IfExpr) e;
            String elseL = newLabel(), endL = newLabel();
            emitCond(i.cond(), elseL);
            emit(i.then());
            ins("jmp " + endL);
            sb.append(elseL).append(":\n");
            emit(i.otherwise());
            sb.append(endL).append(":\n");
        }
    }

    /** Primitive call; leaves the result in rax. */
    private void emitPrim(Ir.PrimCall c) {
        for (Ir.Expr a : c.args()) emit(a);
        if (c.args().size() == 2) ins("pop rsi");
        ins("pop rdi");
        ins("call rt_" + c.op().name);
    }

    private void emitCond(Ir.Expr cond, String elseLabel) {
        emit(cond);
        ins("pop rdi");
        ins("call rt_truthy");
        ins("test eax, eax");
        ins("jz " + elseLabel);
    }

    /** Emits code that returns the value of e from the current function. */
    private void emitTail(Ir.Expr e) {
        if (e instanceof Ir.Apply a) {
            emit(a.fn());
            emit(a.arg());
            ins("pop rsi", "argument");
            ins("pop rdi", "closure");
            ins("cmp qword [rdi], 2");
            ins("jne rt_err_notfn");
            ins("leave");
            ins("jmp qword [rdi+8]", "tail call");
        } else if (e instanceof Ir.IfExpr i) {
            String elseL = newLabel();
            emitCond(i.cond(), elseL);
            emitTail(i.then());
            sb.append(elseL).append(":\n");
            emitTail(i.otherwise());
        } else if (e instanceof Ir.PrimCall c) {
            emitPrim(c);
            ins("leave");
            ins("ret");
        } else {
            emit(e);
            ins("pop rax");
            ins("leave");
            ins("ret");
        }
    }

    /** NASM db operand for a NUL-terminated UTF-8 string. */
    private static String bytes(String s) {
        StringBuilder out = new StringBuilder();
        StringBuilder run = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if (c >= 32 && c < 127 && c != '"' && c != '\\') run.append((char) c);
            else {
                if (run.length() > 0) { out.append('"').append(run).append("\", "); run.setLength(0); }
                out.append(c).append(", ");
            }
        }
        if (run.length() > 0) out.append('"').append(run).append("\", ");
        return out.append('0').toString();
    }
}
