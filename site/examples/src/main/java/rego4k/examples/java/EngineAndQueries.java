package rego4k.examples.java;

import rego4k.Rego;
import rego4k.ast.Expr;
import rego4k.ast.Module;
import rego4k.budgets.Budget;
import rego4k.builtins.Builtins;
import rego4k.caches.RegoCache;
import rego4k.caches.lru.CacheStatistics;
import rego4k.caches.lru.LruCache;
import rego4k.engines.StandardRego;
import rego4k.errors.RegoException;
import rego4k.evaluator.QueryResult;
import rego4k.evaluator.tracers.TraceEvent;
import rego4k.evaluator.tracers.explanations.Explanation;
import rego4k.parser.grammar.Parser;
import rego4k.partial.PartialResult;
import rego4k.provided.ProvidedBuiltins;
import rego4k.re2.Re2Engine;
import rego4k.stdlib.PureBuiltins;
import rego4k.values.Obj;
import rego4k.values.Value;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Demonstrates Java ergonomics for {@link Rego}, compilation, queries, caches, budgets, and errors.
 */
@SuppressWarnings({"UnnecessaryLocalVariable", "NullableProblems"})
public final class EngineAndQueries {
    private EngineAndQueries() {
    }

    /**
     * Compiles a policy directory and evaluates {@code data.authz.allow} in one step.
     */
    public static boolean checkAccess(Path policies, Value input) {
        // example java-start
        Rego rego = StandardRego.create(Re2Engine.INSTANCE);
        Rego.Policy policy = rego.compileFiles(policies);
        boolean allowed = policy.allowed("data.authz.allow", input);
        // example end
        return allowed;
    }

    /**
     * Builds the standard engine from Java.
     */
    public static Rego standardEngine() {
        return StandardRego.create(Re2Engine.INSTANCE);
    }

    /**
     * Builds a pure engine with a fixed clock, zone, and cache.
     */
    public static Rego reproducibleEngine(Instant fixedTime, RegoCache cache) {
        // example java-builder
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE)
            .plus(ProvidedBuiltins.stdlib());

        Rego rego = Rego.builder(builtins)
            .clock(InstantSource.fixed(fixedTime))
            .localZone(ZoneId.of("Europe/London"))
            .cache(cache)
            .pure(true)
            .build();

        // example end
        return rego;
    }

    /**
     * Compiles a directory of policies from Java.
     */
    public static Rego.Policy compileDirectory(Rego rego, Path policies) {
        return rego.compileFiles(policies);
    }

    /**
     * Compiles an in-memory Rego source string, using the engine cache.
     */
    public static Rego.Policy compileString(Rego rego, String fileName, String source) {
        return rego.compile(fileName, source);
    }

    /**
     * Evaluates {@code data.authz.allow} on a compiled policy.
     */
    public static boolean evaluateAllowed(Rego.Policy policy, Value input) {
        return policy.allowed("data.authz.allow", input);
    }

    /**
     * Evaluates a query expression and returns its value, or {@code null} if undefined.
     */
    public static Value evaluateValue(Rego.Policy policy, String query, Value input) {
        return policy.eval(query, input);
    }

    /**
     * Runs a prepared query with a custom timestamp, print hook, and strict builtin errors.
     */
    public static QueryResult evaluatePreparedAt(
        Rego.Policy policy,
        String query,
        Value input,
        Instant timestamp,
        boolean strictBuiltinErrors,
        List<String> printed
    ) {
        // example java-prepared
        QueryResult result = policy.prepare(query)
            .query()
            .input(input)
            .timestamp(timestamp)
            .localZone(ZoneId.of("UTC"))
            .strictBuiltinErrors(strictBuiltinErrors)
            .printHook(printed::add)
            .execute();
        // example end
        return result;
    }

    /**
     * Traces a query and formats OPA's full explanation.
     */
    public static List<String> explainQuery(Rego.Policy policy, String query, Value input) {
        List<TraceEvent> events = new ArrayList<>();
        policy.query(query, input, Obj.EMPTY, false, events::add);
        return Explanation.FULL.lines(events);
    }

    /**
     * Runs partial evaluation on a policy with an unknown reference.
     */
    public static PartialResult partialEvaluate(Rego.Policy policy, String query, Value input, List<String> unknowns) {
        return policy.partial(query, input, Obj.EMPTY, unknowns);
    }

    /**
     * Constructs a time-limited and step-limited {@link Budget}.
     */
    public static Budget limitedBudget(Duration time, long steps) {
        return new Budget(time, steps);
    }

    /**
     * Constructs a step-only {@link Budget}.
     */
    public static Budget stepBudget(long steps) {
        return Budget.ofSteps(steps);
    }

    /**
     * Compiles a directory twice with an {@link LruCache} and returns its statistics.
     */
    public static CacheStatistics cacheStatistics(Path policies) {
        LruCache cache = RegoCache.create(64L * 1024 * 1024, 100);
        Rego rego = StandardRego.create(Re2Engine.INSTANCE, cache);
        rego.compileFiles(policies);
        rego.compileFiles(policies);
        return cache.getStatistics();
    }

    /**
     * Decorates {@link Parser} to record each parsed file name.
     */
    public static List<String> decorateParser(Path policies) {
        List<String> parsed = new ArrayList<>();
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE);
        Parser delegate = Parser.create(builtins);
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
        Rego rego = Rego.builder(builtins).parser(recording).build();
        rego.compileFiles(policies);
        return parsed;
    }

    /**
     * Catches {@link RegoException} and reads its static error code and formatted message.
     */
    public static String catchParseError(String brokenSource) {
        Rego rego = standardEngine();
        try {
            compileString(rego, "broken.rego", brokenSource);
            throw new IllegalStateException("expected a parse error");
        } catch (RegoException e) {
            if (!RegoException.PARSE.equals(e.getCode())) {
                throw new IllegalStateException("unexpected code: " + e.getCode(), e);
            }
            return e.getCode() + ": " + e.getMessage();
        }
    }
}
