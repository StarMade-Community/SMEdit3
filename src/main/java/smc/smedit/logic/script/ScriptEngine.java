package smc.smedit.logic.script;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * One Python session on GraalPy (see {@link PythonRuntime}): the console and
 * the scripts it runs share it, so variables and imports stick around, as in
 * Blender. Python gets the {@code smedit} module (smedit.py) over a
 * {@link ScriptHost}; its print output and tracebacks go to {@link Output}s.
 *
 * <p>Use from one thread at a time, except {@link #interrupt}. GraalPy lives
 * in its own class loader, so it is driven by reflection.
 *
 * <p>Scripts have the same access as SMEdit itself (files, Java classes),
 * like Blender's: only run scripts you trust.
 */
public final class ScriptEngine implements AutoCloseable {

    /** Where Python's stdout or stderr text goes. */
    public interface Output {
        void write(String text);
    }

    /** Sets up stdout/stderr, the smedit module and the console namespace (C, D). */
    private static final String BOOT = String.join("\n",
            "import sys, types, code, rlcompleter",
            "class _Out:",
            "    def __init__(self, w): self._w = w",
            "    def write(self, s): self._w.write(s); return len(s)",
            "    def flush(self): pass",
            "    def isatty(self): return False",
            "sys.stdout, sys.stderr = _Out(_smedit_out), _Out(_smedit_err)",
            "smedit = types.ModuleType('smedit')",
            "smedit._host = _smedit_host",
            "exec(compile(_smedit_src, 'smedit.py', 'exec'), smedit.__dict__)",
            "sys.modules['smedit'] = smedit",
            "_ns = {'__name__': '__console__', 'smedit': smedit, 'C': smedit.context, 'D': smedit.data}",
            "import builtins, pydoc",
            "builtins.help = pydoc.help  # normally added by site, which embedded GraalPy skips",
            "class _Console(code.InteractiveConsole):",
            "    def showtraceback(self):",
            "        t, v, tb = sys.exc_info()",
            "        if tb is None:  # a Java error (e.g. from a tool) has no Python traceback; its message says it",
            "            self.write((v.getMessage() if hasattr(v, 'getMessage') else f'{t.__name__}: {v}') + '\\n')",
            "        else:",
            "            super().showtraceback()",
            "_console = _Console(_ns, filename='<console>')",
            "_completer = rlcompleter.Completer(_ns)",
            "def _complete(text):",
            "    out = []",
            "    while len(out) < 500:",
            "        m = _completer.complete(text, len(out))",
            "        if m is None: break",
            "        out.append(m)",
            "    return out",
            "def _run_source(src, path):",
            "    try:",
            "        exec(compile(src, path, 'exec'), {'__name__': '__main__', '__file__': path, 'smedit': smedit})",
            "    except SystemExit: pass",
            "    except BaseException: _console.showtraceback()",
            "def _run_file(path):",
            "    with open(path, encoding='utf-8') as f: _run_source(f.read(), path)",
            "def _run_menu(label):",
            "    try: smedit._menu[label]()",
            "    except SystemExit: pass",
            "    except BaseException: _console.showtraceback()",
            "del _Out, _Console, _smedit_out, _smedit_err, _smedit_host, _smedit_src",
            "");

    private static Object sEngine;
    private static Class<?> sContext;

    private final ScriptHost mHost;
    private final Output mOut;
    private final Output mErr;
    private volatile Object mContext;
    private Object mPush;
    private Object mComplete;
    private Object mRunFile;
    private Object mRunSource;
    private Object mRunMenu;
    private Object mReset;

    public ScriptEngine(ScriptHost host, Output out, Output err) {
        mHost = host;
        mOut = out;
        mErr = err;
    }

    /**
     * One console line. Returns true when Python needs more lines (an open
     * block or bracket). Errors are printed to the error output, not thrown.
     */
    public synchronized boolean push(String line) throws IOException {
        return Boolean.TRUE.equals(run(() -> asBoolean(execute(mPush, line))));
    }

    /** Runs a script file in a fresh namespace. Errors are printed, not thrown. */
    public synchronized void runFile(File file) throws IOException {
        run(() -> execute(mRunFile, file.getAbsolutePath()));
    }

    /** Runs source text (e.g. from the script editor) as if it were the file {@code name}. */
    public synchronized void runSource(String source, String name) throws IOException {
        run(() -> execute(mRunSource, source, name));
    }

    /** Calls the function a script registered with {@code smedit.menu_item(label, fn)}. */
    public synchronized void runMenuItem(String label) throws IOException {
        run(() -> execute(mRunMenu, label));
    }

    /** Console completions for the expression being typed, e.g. "smedit.ops.mod_". */
    @SuppressWarnings("unchecked")
    public synchronized List<String> complete(String text) throws IOException {
        start();
        final Object v = execute(mComplete, text);
        return (List<String>) call(v.getClass(), v, "as", new Class<?>[]{Class.class}, List.class);
    }

    /** Stops the running command, from any thread. Clears the session if Python won't stop. */
    public void interrupt() {
        final Object ctx = mContext;
        if (ctx == null) {
            return;
        }
        try {
            sContext.getMethod("interrupt", Duration.class).invoke(ctx, Duration.ofSeconds(3));
        } catch (InvocationTargetException e) {
            // Timed out: cancel hard. The next command starts a new session.
            mContext = null;
            call(sContext, ctx, "close", new Class<?>[]{boolean.class}, true);
            mErr.write("Python didn't stop, so the session was reset.\n");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public synchronized void close() {
        final Object ctx = mContext;
        mContext = null;
        if (ctx != null) {
            call(sContext, ctx, "close", new Class<?>[]{boolean.class}, true);
        }
    }

    /** Runs one command as one undo step; an interrupt becomes "Stopped." rather than an error. */
    private Object run(ReflectiveSupplier body) throws IOException {
        start();
        mHost.beginCommand();
        try {
            return body.get();
        } catch (RuntimeException e) {
            if (!isInterrupt(e)) {
                throw e;
            }
            mErr.write("Stopped.\n");
            if (mContext != null) {
                execute(mReset);
            }
            return null;
        } finally {
            mHost.endCommand();
        }
    }

    private interface ReflectiveSupplier {
        Object get();
    }

    private void start() throws IOException {
        if (mContext != null) {
            return;
        }
        if (!PythonRuntime.isInstalled()) {
            throw new IllegalStateException("Python isn't installed yet.");
        }
        init();
        Object b = call(sContext, null, "newBuilder", new Class<?>[]{String[].class}, (Object) new String[]{"python"});
        b = call(b.getClass(), b, "engine", new Class<?>[]{sEngine.getClass()}, sEngine);
        b = call(b.getClass(), b, "allowAllAccess", new Class<?>[]{boolean.class}, true);
        final Object ctx = call(b.getClass(), b, "build", new Class<?>[0]);
        final Object bindings = call(sContext, ctx, "getBindings", new Class<?>[]{String.class}, "python");
        final Class<?>[] put = {String.class, Object.class};
        call(bindings.getClass(), bindings, "putMember", put, "_smedit_host", mHost);
        call(bindings.getClass(), bindings, "putMember", put, "_smedit_out", mOut);
        call(bindings.getClass(), bindings, "putMember", put, "_smedit_err", mErr);
        call(bindings.getClass(), bindings, "putMember", put, "_smedit_src", resource("smedit.py"));
        call(sContext, ctx, "eval", new Class<?>[]{String.class, CharSequence.class}, "python", BOOT);
        final Class<?>[] get = {String.class};
        final Object console = call(bindings.getClass(), bindings, "getMember", get, "_console");
        mPush = call(console.getClass(), console, "getMember", get, "push");
        mReset = call(console.getClass(), console, "getMember", get, "resetbuffer");
        mComplete = call(bindings.getClass(), bindings, "getMember", get, "_complete");
        mRunFile = call(bindings.getClass(), bindings, "getMember", get, "_run_file");
        mRunSource = call(bindings.getClass(), bindings, "getMember", get, "_run_source");
        mRunMenu = call(bindings.getClass(), bindings, "getMember", get, "_run_menu");
        mContext = ctx;
    }

    /** One shared engine, so a reset session skips most of GraalPy's startup. */
    private static synchronized void init() throws IOException {
        if (sEngine != null) {
            return;
        }
        final ClassLoader cl = PythonRuntime.loader();
        try {
            sContext = cl.loadClass("org.graalvm.polyglot.Context");
            final Class<?> engine = cl.loadClass("org.graalvm.polyglot.Engine");
            Object eb = call(engine, null, "newBuilder", new Class<?>[0]);
            // SMEdit's bundled Java has no Graal JIT; GraalPy still runs (about 3x
            // slower than CPython), so skip its "interpreter only" warning.
            eb = call(eb.getClass(), eb, "option", new Class<?>[]{String.class, String.class},
                    "engine.WarnInterpreterOnly", "false");
            sEngine = call(eb.getClass(), eb, "build", new Class<?>[0]);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("The installed Python runtime doesn't match this SMEdit", e);
        }
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = ScriptEngine.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException(name + " is missing from SMEdit");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Object execute(Object fn, Object... args) {
        return call(fn.getClass(), fn, "execute", new Class<?>[]{Object[].class}, (Object) args);
    }

    private static boolean asBoolean(Object value) {
        return (boolean) call(value.getClass(), value, "asBoolean", new Class<?>[0]);
    }

    private static boolean isInterrupt(RuntimeException e) {
        final Throwable t = e.getCause();
        if (t == null || !t.getClass().getName().equals("org.graalvm.polyglot.PolyglotException")) {
            return false;
        }
        try {
            return (boolean) t.getClass().getMethod("isInterrupted").invoke(t)
                    || (boolean) t.getClass().getMethod("isCancelled").invoke(t);
        } catch (ReflectiveOperationException ex) {
            return false;
        }
    }

    /** Reflective call. GraalPy's own errors come back as IllegalStateException with the PolyglotException as cause. */
    private static Object call(Class<?> type, Object target, String method, Class<?>[] params, Object... args) {
        try {
            return type.getMethod(method, params).invoke(target, args);
        } catch (InvocationTargetException e) {
            final Throwable t = e.getCause();
            if (t.getClass().getName().equals("org.graalvm.polyglot.PolyglotException")) {
                throw new IllegalStateException("Python error: " + t.getMessage(), t);
            }
            throw t instanceof RuntimeException r ? r : new IllegalStateException(t);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("The installed Python runtime doesn't match this SMEdit", e);
        }
    }
}
