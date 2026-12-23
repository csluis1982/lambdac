package lambdac.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Element;

import lambdac.CompileError;
import lambdac.Compiler;
import lambdac.Toolchain;

/** Swing front end: source editor, generated C / NASM views, build-and-run console. */
public final class MainWindow extends JFrame {

    static final String[] EXAMPLES = {
        "basics.lmb", "factorial.lmb", "fibonacci.lmb", "church.lmb", "combinators.lmb", "higher_order.lmb", "strings.lmb"
    };

    private static final String WELCOME = """
            -- Lambda calculus compiler: write definitions and expressions separated by ';'
            -- Every top-level expression is evaluated and printed.
            --   \\x. body   or   λx. body       lambda (several parameters: \\x y. body)
            --   f x y = body                   definition (may be recursive)
            --   let x = e in body,  if c then a else b,  + - * / % ++ == != < > <= >=
            -- Ctrl+Enter compiles, F5 runs the C version, F6 runs the NASM version.

            square = \\x. x * x;
            fact n = if n <= 1 then 1 else n * fact (n - 1);

            square 12;
            fact 10;
            "lambda" ++ " " ++ "calculus"
            """;

    private final JTextArea editor = codeArea(true);
    private final JTextArea cView = codeArea(false);
    private final JTextArea nasmView = codeArea(false);
    private final JTextArea tokensView = codeArea(false);
    private final JTextArea astView = codeArea(false);
    private final JTextArea irView = codeArea(false);
    private final JTextArea console = codeArea(false);
    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel status = new JLabel(" ");
    private final JLabel tools = new JLabel(" ");
    private final Timer recompileTimer;

    private Path currentFile;
    private boolean dirty = false;
    private Compiler.Result lastResult;
    private final List<Action> runActions = new ArrayList<>();
    private Object errorHighlight;

    private MainWindow(Path file) {
        super("lambdac");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                if (confirmDiscard()) System.exit(0);
            }
        });

        Action compile = action("Compile", "Compile and show the generated code (Ctrl+Enter)",
                KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK), e -> compileNow(true));
        Action runC = action("Run C", "Compile with gcc and run (F5)", KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0),
                e -> run(List.of(Toolchain.Target.C)));
        Action runNasm = action("Run NASM", "Assemble with nasm, link with gcc and run (F6)",
                KeyStroke.getKeyStroke(KeyEvent.VK_F6, 0), e -> run(List.of(Toolchain.Target.NASM)));
        Action runBoth = action("Run both", "Run the C and the NASM versions and compare (F7)",
                KeyStroke.getKeyStroke(KeyEvent.VK_F7, 0), e -> run(List.of(Toolchain.Target.C, Toolchain.Target.NASM)));
        runActions.addAll(List.of(runC, runNasm, runBoth));
        Action newFile = action("New", "New program", KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK), e -> newFile());
        Action open = action("Open…", "Open a .lmb file", KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK), e -> openFile());
        Action save = action("Save", "Save the program", KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK), e -> save(false));
        Action saveAs = action("Save As…", "Save the program under a new name", null, e -> save(true));
        Action saveC = action("Save C code…", "Write the generated C file", null, e -> saveGenerated(Toolchain.Target.C));
        Action saveAsm = action("Save NASM code…", "Write the generated .asm file", null, e -> saveGenerated(Toolchain.Target.NASM));
        Action clear = action("Clear console", "Clear the output console", null, e -> console.setText(""));

        // ---- menus
        JMenuBar bar = new JMenuBar();
        JMenu fileMenu = new JMenu("File");
        for (Action a : List.of(newFile, open, save, saveAs)) fileMenu.add(new JMenuItem(a));
        fileMenu.addSeparator();
        fileMenu.add(new JMenuItem(saveC));
        fileMenu.add(new JMenuItem(saveAsm));
        fileMenu.addSeparator();
        fileMenu.add(new JMenuItem(action("Exit", null, null, e -> { if (confirmDiscard()) System.exit(0); })));
        bar.add(fileMenu);

        JMenu examples = new JMenu("Examples");
        for (String ex : EXAMPLES) examples.add(new JMenuItem(action(ex, null, null, e -> loadExample(ex))));
        bar.add(examples);

        JMenu buildMenu = new JMenu("Build");
        for (Action a : List.of(compile, runC, runNasm, runBoth)) buildMenu.add(new JMenuItem(a));
        buildMenu.addSeparator();
        buildMenu.add(new JMenuItem(clear));
        bar.add(buildMenu);

        JMenu help = new JMenu("Help");
        help.add(new JMenuItem(action("Language reference", null, null, e -> showHelp())));
        bar.add(help);
        setJMenuBar(bar);

        // ---- toolbar
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        for (Action a : List.of(newFile, open, save)) tb.add(button(a));
        tb.addSeparator();
        for (Action a : List.of(compile, runC, runNasm, runBoth)) tb.add(button(a));
        tb.addSeparator();
        tb.add(button(clear));

        // ---- layout
        JScrollPane editorScroll = new JScrollPane(editor);
        editorScroll.setRowHeaderView(new LineNumbers(editor));
        JPanel left = titled("Source (lambda calculus)", editorScroll);

        tabs.addTab("C", new JScrollPane(cView));
        tabs.addTab("NASM", new JScrollPane(nasmView));
        tabs.addTab("Tokens", new JScrollPane(tokensView));
        tabs.addTab("AST", new JScrollPane(astView));
        tabs.addTab("IR (closure converted)", new JScrollPane(irView));
        JPanel right = titled("Generated code", tabs);

        JSplitPane top = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        top.setResizeWeight(0.42);
        JSplitPane main = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, titled("Output", new JScrollPane(console)));
        main.setResizeWeight(0.72);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        statusBar.add(status, BorderLayout.CENTER);
        statusBar.add(tools, BorderLayout.EAST);

        getContentPane().add(tb, BorderLayout.NORTH);
        getContentPane().add(main, BorderLayout.CENTER);
        getContentPane().add(statusBar, BorderLayout.SOUTH);

        // ---- behaviour
        recompileTimer = new Timer(500, e -> compileNow(false));
        recompileTimer.setRepeats(false);
        editor.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { changed(); }
            public void removeUpdate(DocumentEvent e) { changed(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        bindKey(compile);
        for (Action a : runActions) bindKey(a);

        if (file != null) loadFile(file);
        else { editor.setText(WELCOME); dirty = false; updateTitle(); }
        editor.setCaretPosition(0);
        compileNow(false);
        checkTools();

        setSize(new Dimension(1300, 820));
        setLocationRelativeTo(null);
    }

    public static void open(Path file) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // keep default look and feel
            }
            new MainWindow(file).setVisible(true);
        });
    }

    // ------------------------------------------------------------------ helpers

    private static JTextArea codeArea(boolean editable) {
        JTextArea a = new JTextArea();
        a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        a.setEditable(editable);
        a.setTabSize(4);
        a.setMargin(new Insets(4, 6, 4, 6));
        return a;
    }

    private static JPanel titled(String title, JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        JLabel l = new JLabel(title);
        l.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        l.setFont(l.getFont().deriveFont(Font.BOLD));
        p.add(l, BorderLayout.NORTH);
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private static JButton button(Action a) {
        JButton b = new JButton(a);
        b.setFocusable(false);
        return b;
    }

    private interface Handler { void handle(ActionEvent e); }

    private static Action action(String name, String tip, KeyStroke key, Handler h) {
        AbstractAction a = new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                h.handle(e);
            }
        };
        if (tip != null) a.putValue(Action.SHORT_DESCRIPTION, tip);
        if (key != null) a.putValue(Action.ACCELERATOR_KEY, key);
        return a;
    }

    private void bindKey(Action a) {
        KeyStroke k = (KeyStroke) a.getValue(Action.ACCELERATOR_KEY);
        if (k == null) return;
        String id = (String) a.getValue(Action.NAME);
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(k, id);
        getRootPane().getActionMap().put(id, a);
        editor.getInputMap().put(k, id);
        editor.getActionMap().put(id, a);
    }

    private void changed() {
        if (!dirty) { dirty = true; updateTitle(); }
        recompileTimer.restart();
    }

    private void updateTitle() {
        String name = currentFile == null ? "untitled.lmb" : currentFile.getFileName().toString();
        setTitle((dirty ? "• " : "") + name + " — lambdac (lambda calculus → C / NASM)");
    }

    private String sourceName() {
        return currentFile == null ? "untitled.lmb" : currentFile.getFileName().toString();
    }

    // ------------------------------------------------------------------ compile

    /** Compiles the editor contents; returns false on error. */
    private boolean compileNow(boolean report) {
        recompileTimer.stop();
        clearErrorHighlight();
        try {
            Compiler.Result r = Compiler.compile(editor.getText(), sourceName());
            lastResult = r;
            keepScroll(cView, r.c());
            keepScroll(nasmView, r.nasm());
            keepScroll(tokensView, r.tokenDump());
            keepScroll(astView, r.astDump());
            keepScroll(irView, r.irDump());
            status.setForeground(new Color(0x2E7D32));
            status.setText("Compiled: " + r.ir().functions.size() + " lambda(s), " + r.ir().globals.size()
                    + " definition(s), " + r.c().lines().count() + " lines of C, " + r.nasm().lines().count() + " lines of NASM");
            if (report) log("Compiled " + sourceName() + " successfully.\n");
            return true;
        } catch (CompileError e) {
            lastResult = null;
            status.setForeground(new Color(0xC62828));
            status.setText("Error: " + e);
            highlightLine(e.line());
            if (report) log(sourceName() + ": " + e + "\n");
            return false;
        }
    }

    private static void keepScroll(JTextArea area, String text) {
        if (text.equals(area.getText())) return;
        Rectangle vis = area.getVisibleRect();
        area.setText(text);
        SwingUtilities.invokeLater(() -> area.scrollRectToVisible(vis));
    }

    private void highlightLine(int line) {
        if (line <= 0) return;
        try {
            Element el = editor.getDocument().getDefaultRootElement().getElement(Math.min(line, editor.getLineCount()) - 1);
            errorHighlight = editor.getHighlighter().addHighlight(el.getStartOffset(), el.getEndOffset(),
                    new DefaultHighlighter.DefaultHighlightPainter(new Color(255, 205, 210)));
        } catch (BadLocationException ignored) {
            // nothing to highlight
        }
    }

    private void clearErrorHighlight() {
        if (errorHighlight != null) editor.getHighlighter().removeHighlight(errorHighlight);
        errorHighlight = null;
    }

    // ------------------------------------------------------------------ run

    private void run(List<Toolchain.Target> targets) {
        if (!compileNow(true)) return;
        Compiler.Result r = lastResult;
        for (Action a : runActions) a.setEnabled(false);
        status.setForeground(Color.DARK_GRAY);
        status.setText("Building and running…");

        new SwingWorker<Void, String>() {
            @Override
            protected Void doInBackground() {
                List<String> outputs = new ArrayList<>();
                for (Toolchain.Target t : targets) {
                    publish("\n━━━━ " + t + " ━━━━\n");
                    Path dir = null;
                    try {
                        dir = Files.createTempDirectory("lambdac-gui");
                        String code = t == Toolchain.Target.C ? r.c() : r.nasm();
                        Toolchain.BuildResult b = Toolchain.buildAndRun(t, code, dir, "prog", 10);
                        for (Toolchain.ProcResult s : b.steps()) {
                            publish("$ " + String.join(" ", shorten(s.command(), dir)) + "   (" + s.millis() + " ms)\n");
                            if (!s.stdout().isEmpty()) publish(s.stdout());
                            if (!s.stderr().isEmpty()) publish(s.stderr());
                            if (!s.ok()) publish("✗ build failed (exit code " + s.exitCode() + ")\n");
                        }
                        Toolchain.ProcResult run = b.run();
                        if (run != null) {
                            publish("$ ./prog\n");
                            publish(run.stdout());
                            if (!run.stderr().isEmpty()) publish(run.stderr());
                            if (run.timedOut()) publish("✗ stopped after 10 s (time limit)\n");
                            else publish("→ exit code " + run.exitCode() + ", " + run.millis() + " ms\n");
                            outputs.add(run.stdout());
                        }
                    } catch (IOException ex) {
                        publish("✗ " + ex.getMessage() + "\n");
                    } finally {
                        if (dir != null) deleteTree(dir);
                    }
                }
                if (outputs.size() == 2)
                    publish(outputs.get(0).equals(outputs.get(1))
                            ? "\n✓ C and NASM produced identical output.\n"
                            : "\n✗ C and NASM outputs differ!\n");
                return null;
            }

            @Override
            protected void process(List<String> chunks) {
                for (String c : chunks) log(c);
            }

            @Override
            protected void done() {
                for (Action a : runActions) a.setEnabled(true);
                compileNow(false);
            }
        }.execute();
    }

    private static List<String> shorten(List<String> cmd, Path dir) {
        List<String> out = new ArrayList<>();
        String prefix = dir.toString() + java.io.File.separator;
        for (String s : cmd) out.add(s.startsWith(prefix) ? s.substring(prefix.length()) : s);
        return out;
    }

    private static void deleteTree(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // best effort
        }
    }

    private void log(String s) {
        console.append(s);
        console.setCaretPosition(console.getDocument().getLength());
    }

    private void checkTools() {
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                boolean cc = Toolchain.available(Toolchain.CC);
                boolean nasm = Toolchain.available(Toolchain.NASM);
                return Toolchain.CC + (cc ? " ✓" : " ✗ (not found)") + "    " + Toolchain.NASM + (nasm ? " ✓" : " ✗ (not found)");
            }

            @Override
            protected void done() {
                try {
                    tools.setText(get());
                } catch (Exception ignored) {
                    tools.setText("");
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ files

    private boolean confirmDiscard() {
        if (!dirty) return true;
        int c = JOptionPane.showConfirmDialog(this, "Discard unsaved changes?", "lambdac", JOptionPane.YES_NO_OPTION);
        return c == JOptionPane.YES_OPTION;
    }

    private void newFile() {
        if (!confirmDiscard()) return;
        currentFile = null;
        editor.setText("");
        dirty = false;
        updateTitle();
    }

    private JFileChooser chooser() {
        JFileChooser fc = new JFileChooser(currentFile != null ? currentFile.getParent().toFile() : new java.io.File("."));
        return fc;
    }

    private void openFile() {
        if (!confirmDiscard()) return;
        JFileChooser fc = chooser();
        fc.setFileFilter(new FileNameExtensionFilter("Lambda programs (*.lmb, *.lc, *.txt)", "lmb", "lc", "txt"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) loadFile(fc.getSelectedFile().toPath());
    }

    private void loadFile(Path p) {
        try {
            editor.setText(Files.readString(p));
            editor.setCaretPosition(0);
            currentFile = p;
            dirty = false;
            updateTitle();
            compileNow(false);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Cannot open " + p + ":\n" + e.getMessage(), "lambdac", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void loadExample(String name) {
        if (!confirmDiscard()) return;
        String text = null;
        try (InputStream in = MainWindow.class.getResourceAsStream("/examples/" + name)) {
            if (in != null) text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // try the file system below
        }
        if (text == null) {
            Path p = Path.of("examples", name);
            if (Files.exists(p)) { loadFile(p); return; }
            JOptionPane.showMessageDialog(this, "Example not found: " + name);
            return;
        }
        editor.setText(text);
        editor.setCaretPosition(0);
        currentFile = null;
        dirty = false;
        setTitle(name + " (example) — lambdac");
        compileNow(false);
    }

    private void save(boolean as) {
        Path target = currentFile;
        if (as || target == null) {
            JFileChooser fc = chooser();
            fc.setSelectedFile(new java.io.File(sourceName()));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            target = fc.getSelectedFile().toPath();
        }
        try {
            Files.writeString(target, editor.getText());
            currentFile = target;
            dirty = false;
            updateTitle();
            log("Saved " + target + "\n");
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Cannot save:\n" + e.getMessage(), "lambdac", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveGenerated(Toolchain.Target t) {
        if (!compileNow(true)) return;
        String ext = t == Toolchain.Target.C ? ".c" : ".asm";
        JFileChooser fc = chooser();
        String base = sourceName().replaceFirst("\\.[^.]*$", "");
        fc.setSelectedFile(new java.io.File(base + ext));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path p = fc.getSelectedFile().toPath();
        try {
            Files.writeString(p, t == Toolchain.Target.C ? lastResult.c() : lastResult.nasm());
            log("Wrote " + p + "\n");
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Cannot save:\n" + e.getMessage(), "lambdac", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showHelp() {
        JTextArea a = codeArea(false);
        a.setText(HELP);
        a.setCaretPosition(0);
        JScrollPane sp = new JScrollPane(a);
        sp.setPreferredSize(new Dimension(640, 520));
        JOptionPane.showMessageDialog(this, sp, "Language reference", JOptionPane.PLAIN_MESSAGE);
    }

    static final String HELP = """
            PROGRAM
              Top-level items separated by ';'. Each item is either
                name p1 p2 ... = expr      a definition (may refer to itself: recursion)
                expr                       evaluated, and its value printed

            EXPRESSIONS
              \\x. e      λx. e      \\x -> e     lambda abstraction
              \\x y z. e                        same as \\x. \\y. \\z. e
              f a b                            application (left-associative)
              let x = e1 in e2                 local binding (let f x = ... in ... too)
              if c then a else b               0 is false, everything else is true
              123   3.14   1e9                 numbers (64-bit floating point)
              "text\\n"                         strings
              ( e )   (+)   (==)               grouping, operators as functions

            OPERATORS (lowest to highest precedence)
              == != < > <= >=                  comparison, result 1 or 0
              + - ++                           arithmetic, string concatenation
              * / %                            arithmetic
              -e                               negation
              application

            BUILT-IN FUNCTIONS
              add sub mul div mod eq neq lt gt le ge concat
              show x      number → string
              print x     prints x on its own line and returns x

            COMMENTS
              -- to end of line,  # to end of line

            EVALUATION
              Call-by-value, left to right. Use the Z combinator (not Y)
              for anonymous recursion, or simply a recursive definition.
              Calls in tail position do not grow the stack.
            """;

    // ------------------------------------------------------------------ line numbers

    private static final class LineNumbers extends JComponent {
        private final JTextArea area;

        LineNumbers(JTextArea area) {
            this.area = area;
            setFont(area.getFont());
            setForeground(Color.GRAY);
            area.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void removeUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void changedUpdate(DocumentEvent e) { repaint(); }
            });
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            int digits = Math.max(3, String.valueOf(area.getLineCount()).length());
            return new Dimension(fm.charWidth('0') * digits + 14, area.getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Rectangle clip = g.getClipBounds();
            g.setColor(getBackground() != null ? getBackground().darker() : Color.LIGHT_GRAY);
            FontMetrics fm = g.getFontMetrics(getFont());
            int lineHeight = fm.getHeight();
            int top = area.getInsets().top;
            int first = Math.max(0, (clip.y - top) / lineHeight);
            int last = Math.min(area.getLineCount(), (clip.y + clip.height - top) / lineHeight + 1);
            g.setColor(Color.GRAY);
            for (int i = first; i < last; i++) {
                String s = String.valueOf(i + 1);
                int y = top + i * lineHeight + fm.getAscent();
                g.drawString(s, getWidth() - fm.stringWidth(s) - 6, y);
            }
        }
    }
}
