package android.compat

import org.graalvm.polyglot.Engine

/**
 * Lazily initialized shared GraalJS [Engine] across disposable QuickJs/Duktape
 * contexts and JavaScriptEngine. Allocates nothing at startup until JS is used,
 * then shares parsed AST/code caches across calls without leaking JS globals.
 */
object GraalJsEngineHolder {
    val engine: Engine by lazy {
        Engine.newBuilder()
            .option("engine.WarnInterpreterOnly", "false")
            .build()
    }
}
