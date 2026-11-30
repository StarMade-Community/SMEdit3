/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.logic.macro;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * Runs Python macros on GraalPy (see {@link PythonRuntime}).
 *
 * <p>A macro sees each entry of {@code props} as a variable ({@code grid},
 * {@code sm}, {@code cb}) plus an {@code smedit} object whose
 * {@code run(tool, *args)} invokes an SMEdit tool, e.g.
 * {@code grid = smedit.run("modSmooth", grid, 3)}. The macro's result is the
 * value of {@code grid} when it finishes.
 *
 * <p>GraalPy lives in its own class loader, so it is driven by reflection.
 *
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class MacroLogic {

    /** Defines the {@code smedit} object macros use; packs args into one list (see {@link Api#call}). */
    private static final String PRELUDE = String.join("\n",
            "class _SMEdit:",
            "    \"\"\"SMEdit's tools, callable from macros.\"\"\"",
            "    def __init__(self, api):",
            "        self._api = api",
            "    def run(self, tool, *args):",
            "        \"\"\"Run an SMEdit tool by name, e.g. grid = smedit.run('modSmooth', grid, 3).\"\"\"",
            "        return self._api.call(tool, list(args))",
            "    def tools(self):",
            "        \"\"\"Names of every tool a macro can run.\"\"\"",
            "        return sorted(self._api.tools())",
            "smedit = _SMEdit(_smedit_api)",
            "del _SMEdit, _smedit_api",
            "");

    private static Object sEngine;
    private static Class<?> sContext;
    private static Class<?> sSource;
    private static Object sHostAccessAll;

    /**
     * What a macro's {@code smedit} object calls. Public with public methods:
     * GraalPy can only call those.
     */
    public static final class Api {

        private final Map<String, Object> mProps;

        Api(Map<String, Object> props) {
            mProps = props;
        }

        /**
         * Runs a tool. Arguments arrive as one list rather than varargs: GraalPy
         * would otherwise spread a list-like first argument into separate ones.
         */
        public Object call(String tool, List<Object> args) {
            return MacroFunctionOpLogic.evaluateFunction(tool, args.toArray(), mProps);
        }

        public String[] tools() {
            return MacroFunctionOpLogic.toolNames();
        }
    }

    public static Object eval(File scriptFile, Map<String, Object> props) throws IOException {
        return eval(Files.readString(scriptFile.toPath(), StandardCharsets.UTF_8), scriptFile.getName(), props);
    }

    /**
     * Runs {@code script} (named {@code name} in error messages) and returns
     * the final value of its {@code grid} variable. Tool errors are rethrown
     * as-is; Python errors become an {@link IllegalStateException} with the
     * Python message and line.
     */
    public static Object eval(String script, String name, Map<String, Object> props) throws IOException {
        if (!PythonRuntime.isInstalled()) {
            throw new IllegalStateException("Python for macros isn't installed yet.");
        }
        Object context = null;
        try {
            init();
            Object b = call(sContext, null, "newBuilder", new Class<?>[]{String[].class}, (Object) new String[]{"python"});
            b = call(b.getClass(), b, "engine", new Class<?>[]{sEngine.getClass()}, sEngine);
            // Macros are the user's own local scripts; they may call any public
            // method on the objects SMEdit hands them (but can't look up classes).
            b = call(b.getClass(), b, "allowHostAccess", new Class<?>[]{sHostAccessAll.getClass()}, sHostAccessAll);
            context = call(b.getClass(), b, "build", new Class<?>[0]);
            final Object bindings = call(sContext, context, "getBindings", new Class<?>[]{String.class}, "python");
            final Class<?>[] putParams = {String.class, Object.class};
            call(bindings.getClass(), bindings, "putMember", putParams, "_smedit_api", new Api(props));
            for (Map.Entry<String, Object> e : props.entrySet()) {
                call(bindings.getClass(), bindings, "putMember", putParams, e.getKey().replace('.', '_'), e.getValue());
            }
            call(sContext, context, "eval", new Class<?>[]{String.class, CharSequence.class}, "python", PRELUDE);
            Object sb = call(sSource, null, "newBuilder", new Class<?>[]{String.class, CharSequence.class, String.class},
                    "python", script, name);
            final Object source = call(sb.getClass(), sb, "build", new Class<?>[0]);
            call(sContext, context, "eval", new Class<?>[]{sSource}, source);
            return unwrap(call(bindings.getClass(), bindings, "getMember", new Class<?>[]{String.class}, "grid"));
        } finally {
            if (context != null) {
                try {
                    call(sContext, context, "close", new Class<?>[0]);
                } catch (RuntimeException ignored) {
                    // already failing or closed
                }
            }
        }
    }

    /** One shared engine, so later macros skip most of GraalPy's startup. */
    private static synchronized void init() throws IOException {
        if (sEngine != null) {
            return;
        }
        final ClassLoader cl = PythonRuntime.loader();
        try {
            sContext = cl.loadClass("org.graalvm.polyglot.Context");
            sSource = cl.loadClass("org.graalvm.polyglot.Source");
            sHostAccessAll = cl.loadClass("org.graalvm.polyglot.HostAccess").getField("ALL").get(null);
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

    /** A Python value back to Java: SMEdit objects come back as themselves, None as null. */
    private static Object unwrap(Object value) {
        if (value == null) {
            return null;
        }
        final Class<?> c = value.getClass();
        if ((boolean) call(c, value, "isHostObject", new Class<?>[0])) {
            return call(c, value, "asHostObject", new Class<?>[0]);
        }
        if ((boolean) call(c, value, "isNull", new Class<?>[0])) {
            return null;
        }
        throw new IllegalStateException("The macro set grid to " + value + ", which isn't an SMEdit grid");
    }

    /** Reflective call that turns GraalPy's PolyglotException into a readable error. */
    private static Object call(Class<?> type, Object target, String method, Class<?>[] params, Object... args) {
        try {
            return type.getMethod(method, params).invoke(target, args);
        } catch (InvocationTargetException e) {
            throw translate(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("The installed Python runtime doesn't match this SMEdit", e);
        }
    }

    /**
     * The macro line where a Python error happened: the innermost Python stack
     * frame's line (the exception's own location spans the whole script).
     */
    private static Integer guestLine(Throwable t) throws ReflectiveOperationException {
        final Iterable<?> frames = (Iterable<?>) t.getClass().getMethod("getPolyglotStackTrace").invoke(t);
        for (Object f : frames) {
            final Class<?> fc = f.getClass();
            if (!(boolean) fc.getMethod("isGuestFrame").invoke(f)) {
                continue;
            }
            final Object loc = fc.getMethod("getSourceLocation").invoke(f);
            if (loc != null) {
                return (Integer) loc.getClass().getMethod("getStartLine").invoke(loc);
            }
        }
        return null;
    }

    private static RuntimeException translate(Throwable t) {
        if (!t.getClass().getName().equals("org.graalvm.polyglot.PolyglotException")) {
            return t instanceof RuntimeException r ? r : new IllegalStateException(t);
        }
        try {
            if ((boolean) t.getClass().getMethod("isHostException").invoke(t)) {
                final Throwable host = (Throwable) t.getClass().getMethod("asHostException").invoke(t);
                return host instanceof RuntimeException r ? r : new IllegalStateException(host.getMessage(), host);
            }
            String msg = t.getMessage();
            final Integer line = guestLine(t);
            if (line != null && !msg.contains("line ")) {
                msg += " (line " + line + ")";
            }
            return new IllegalStateException("Macro error: " + msg);
        } catch (ReflectiveOperationException e) {
            return new IllegalStateException(t.getMessage(), t);
        }
    }
}
