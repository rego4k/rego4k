package rego4k.examples.java;

import kotlin.Pair;
import rego4k.PolicySourcesKt;
import rego4k.Rego;
import rego4k.RegoKt;
import rego4k.ast.Expr;
import rego4k.ast.Module;
import rego4k.budgets.Budget;
import rego4k.builtins.Builtins;
import rego4k.builtins.contexts.ImpureCalls;
import rego4k.builtins.contexts.PrintHook;
import rego4k.caches.RegoCache;
import rego4k.caches.lru.CacheStatistics;
import rego4k.caches.lru.LruCache;
import rego4k.compiler.Compiler;
import rego4k.engines.StandardRegoKt;
import rego4k.errors.RegoException;
import rego4k.evaluator.Evaluator;
import rego4k.evaluator.QueryResult;
import rego4k.evaluator.tracers.TraceEvent;
import rego4k.evaluator.tracers.explanations.Explanation;
import rego4k.parser.grammar.MetadataBlocks;
import rego4k.parser.grammar.Parser;
import rego4k.partial.PartialOptions;
import rego4k.partial.PartialResult;
import rego4k.provided.ProvidedKt;
import rego4k.re2.Re2Engine;
import rego4k.stdlib.StdlibKt;
import rego4k.values.Obj;
import rego4k.values.Value;
import rego4k.bundles.Bundle;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Demonstrates Java ergonomics for {@link Rego}, compilation, queries, caches, budgets, and errors.
 *
 * <p>Good: standard JDK types ({@link Path}, {@link Instant}, {@link InstantSource}, {@link ZoneId}),
 * unchecked {@link RegoException} with static code constants, Java lambdas for {@code Tracer} and
 * {@code PrintHook}, and small component interfaces for decoration.
 *
 * <p>Bad: {@code *Kt} extension classes, {@code Companion.invoke}, 10-argument calls with no
 * {@code @JvmOverloads}, uncallable {@code @JvmInline} value classes ({@code RegoFileName},
 * {@code RegoFile}, {@code kotlin.time.Duration} in {@link Budget}), and the cache bypass of
 * {@code compileModules}.
 */
public final class EngineAndQueries {
    private EngineAndQueries() {
    }

    /**
     * Builds the standard engine from Java.
     *
     * <p>Kotlin: {@code Rego.standard(Re2Engine)}.
     * Java must call the top-level extension function on {@link StandardRegoKt} and pass all 3
     * arguments, including {@code Rego.Companion}, {@code Re2Engine.INSTANCE}, and the cache.
     */
    public static Rego standardEngine() {
        return StandardRegoKt.standard(
            Rego.Companion,
            Re2Engine.INSTANCE,
            RegoCache.Companion.getNONE()
        );
    }

    /**
     * Builds a pure engine with a fixed clock, zone, and cache.
     *
     * <p>Kotlin sets only the named arguments that change.
     * Java must pass all 10 positional arguments to {@code Rego.Companion.invoke}, and it must
     * manually add {@link RegoKt#getMetadataBuiltins()} when it constructs the default compiler.
     */
    public static Rego reproducibleEngine(Instant fixedTime, RegoCache cache) {
        // Two modules define a top-level class named StdlibKt: rego4k.stdlib.StdlibKt (pure) and
        // rego4k.full.StdlibKt (all builtins). A Java file can import only one by simple name.
        Builtins builtins = StdlibKt.stdlib(Builtins.Pure.INSTANCE, Re2Engine.INSTANCE)
            .plus(ProvidedKt.getStdlib(Builtins.Provided.INSTANCE));
        Builtins withMetadata = builtins.plus(RegoKt.getMetadataBuiltins());
        Parser parser = Parser.Companion.invoke(builtins, MetadataBlocks.ANNOTATIONS);
        Compiler compiler = Compiler.Companion.invoke(withMetadata.getTypes(), builtins.getGenerative());
        return Rego.Companion.invoke(
            builtins,
            parser,
            compiler,
            Evaluator.Companion.invoke(),
            cache,
            InstantSource.fixed(fixedTime),
            ZoneId.of("Europe/London"),
            Obj.Companion.getEMPTY(),
            Budget.Companion.getUNLIMITED(),
            true
        );
    }

    /**
     * Compiles a directory of policies from Java.
     *
     * <p>Kotlin: {@code rego.compile(policies)}.
     * Java calls {@link PolicySourcesKt#compile(Rego, Path...)}.
     */
    public static Rego.Policy compileDirectory(Rego rego, Path policies) {
        return PolicySourcesKt.compile(rego, policies);
    }

    /**
     * Compiles an in-memory Rego source string via {@code parseModule} and {@code compileModules}.
     *
     * <p>Java cannot call {@code rego.compile(Map<RegoFileName, RegoFile>)} because
     * {@code RegoFileName} and {@code RegoFile} are {@code @JvmInline} value classes with private
     * constructors. This workaround compiles the module, but {@code compileModules} bypasses the
     * {@link RegoCache} of the engine.
     */
    public static Rego.Policy compileStringBypassingCache(Rego rego, String fileName, String source) {
        Module module = rego.getParser().parseModule(source, fileName);
        return rego.compileModules(List.of(module));
    }

    /**
     * Compiles an in-memory Rego source string through {@link Bundle} so that the {@link RegoCache}
     * still applies.
     *
     * <p>This workaround requires the {@code rego4k-bundles-core} module, UTF-8 byte encoding, and
     * {@link Pair} just to compile a single string with caching.
     */
    public static Rego.Policy compileStringWithCacheViaBundle(Rego rego, String fileName, String source) {
        Bundle bundle = Bundle.Companion.of(
            List.of(new Pair<>(fileName, source.getBytes(StandardCharsets.UTF_8)))
        );
        return bundle.compile(rego);
    }

    /**
     * Evaluates {@code allowed}, {@code eval}, and {@code query} on a compiled policy.
     *
     * <p>Every call must pass trailing defaults such as {@code Obj.Companion.getEMPTY()} because
     * none of these methods have {@code @JvmOverloads}.
     */
    public static boolean evaluateAllowed(Rego.Policy policy, Value input) {
        return policy.allowed("data.authz.allow", input, Obj.Companion.getEMPTY());
    }

    /**
     * Evaluates a query expression and returns its value, or {@code null} if undefined.
     */
    public static Value evaluateValue(Rego.Policy policy, String query, Value input) {
        return policy.eval(query, input, Obj.Companion.getEMPTY());
    }

    /**
     * Runs a prepared query with a custom timestamp, print hook, and strict builtin errors.
     *
     * <p>Good: {@link PrintHook} is a functional interface, so a Java method reference works.
     * Bad: {@code Prepared.result} requires all 10 positional arguments even to change one option.
     */
    public static QueryResult evaluatePreparedAt(
        Rego.Policy policy,
        String query,
        Value input,
        Instant timestamp,
        boolean strictBuiltinErrors,
        List<String> printed
    ) {
        Rego.Policy.Prepared prepared = policy.prepare(query);
        PrintHook printHook = printed::add;
        return prepared.result(
            input,
            Obj.Companion.getEMPTY(),
            strictBuiltinErrors,
            timestamp,
            ZoneId.of("UTC"),
            Obj.Companion.getEMPTY(),
            null,
            ImpureCalls.Companion.getLIVE(),
            printHook,
            Budget.Companion.getUNLIMITED()
        );
    }

    /**
     * Traces a query and formats OPA's full explanation.
     *
     * <p>Good: {@code Tracer} accepts a Java method reference ({@code events::add}), and
     * {@link Explanation#FULL} is a standard Java enum.
     */
    public static List<String> explainQuery(Rego.Policy policy, String query, Value input) {
        List<TraceEvent> events = new ArrayList<>();
        policy.query(query, input, Obj.Companion.getEMPTY(), false, events::add);
        return Explanation.FULL.lines(events);
    }

    /**
     * Runs partial evaluation on a policy with an unknown reference.
     *
     * <p>Good: {@link PartialOptions} has a no-argument constructor.
     * Bad: {@code policy.partial} still requires all 5 positional arguments.
     */
    public static PartialResult partialEvaluate(Rego.Policy policy, String query, Value input, List<String> unknowns) {
        return policy.partial(query, input, Obj.Companion.getEMPTY(), unknowns, new PartialOptions());
    }

    /**
     * Returns the only {@link Budget} that Java can construct: {@link Budget#UNLIMITED}.
     *
     * <p>Bad: {@link Budget} takes {@code kotlin.time.Duration}, an {@code @JvmInline} value class.
     * Its parameterized constructor is {@code private} in bytecode, and Kotlin's synthetic
     * constructors with {@code DefaultConstructorMarker} are invisible to {@code javac}. Java can
     * call only {@code new Budget()} or {@code Budget.Companion.getUNLIMITED()}, and cannot set a
     * time limit or a step limit at all.
     */
    public static Budget unlimitedBudgetOnly() {
        return new Budget();
    }

    /**
     * Compiles a directory twice with an {@link LruCache} and returns its statistics.
     */
    public static CacheStatistics cacheStatistics(Path policies) {
        LruCache cache = RegoCache.Companion.invoke(64L * 1024 * 1024, 100, InstantSource.system());
        Rego rego = StandardRegoKt.standard(Rego.Companion, Re2Engine.INSTANCE, cache);
        PolicySourcesKt.compile(rego, policies);
        PolicySourcesKt.compile(rego, policies);
        return cache.getStatistics();
    }

    /**
     * Decorates {@link Parser} to record each parsed file name.
     *
     * <p>Good: {@link Parser} is a 2-method interface, so decorating it in Java is straightforward.
     */
    public static List<String> decorateParser(Path policies) {
        List<String> parsed = new ArrayList<>();
        Builtins builtins = StdlibKt.stdlib(Builtins.Pure.INSTANCE, Re2Engine.INSTANCE);
        Parser delegate = Parser.Companion.invoke(builtins, MetadataBlocks.ANNOTATIONS);
        Parser recording = new Parser() {
            @Override
            public Module parseModule(String source, String file) {
                parsed.add(file);
                return delegate.parseModule(source, file);
            }

            // Kotlin defines `typealias Body = List<Expr>`. Type aliases do not exist in Java.
            @Override
            public List<Expr> parseQuery(String source) {
                return delegate.parseQuery(source);
            }
        };
        Builtins withMetadata = builtins.plus(RegoKt.getMetadataBuiltins());
        Rego rego = Rego.Companion.invoke(
            builtins,
            recording,
            Compiler.Companion.invoke(withMetadata.getTypes(), builtins.getGenerative()),
            Evaluator.Companion.invoke(),
            RegoCache.Companion.getNONE(),
            InstantSource.system(),
            ZoneId.systemDefault(),
            Obj.Companion.getEMPTY(),
            Budget.Companion.getUNLIMITED(),
            false
        );
        PolicySourcesKt.compile(rego, policies);
        return parsed;
    }

    /**
     * Catches {@link RegoException} and reads its static error code and formatted message.
     *
     * <p>Good: {@link RegoException} extends {@link RuntimeException}, and its {@code const val}
     * codes such as {@link RegoException#PARSE} are real static fields in Java.
     */
    public static String catchParseError(String brokenSource) {
        Rego rego = standardEngine();
        try {
            compileStringBypassingCache(rego, "broken.rego", brokenSource);
            throw new IllegalStateException("expected a parse error");
        } catch (RegoException e) {
            if (!RegoException.PARSE.equals(e.getCode())) {
                throw new IllegalStateException("unexpected code: " + e.getCode(), e);
            }
            return e.getCode() + ": " + e.getMessage();
        }
    }
}
