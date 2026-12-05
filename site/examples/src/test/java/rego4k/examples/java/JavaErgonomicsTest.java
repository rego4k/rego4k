package rego4k.examples.java;

import org.http4k.core.Response;
import org.http4k.core.Status;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import rego4k.Rego;
import rego4k.RegoKt;
import rego4k.budgets.Budget;
import rego4k.budgets.BudgetMeter;
import rego4k.builtins.Builtins;
import rego4k.builtins.contexts.ImpureCalls;
import rego4k.caches.RegoCache;
import rego4k.caches.lru.CacheStatistics;
import rego4k.caches.lru.LruCache;
import rego4k.compiler.Compiler;
import rego4k.engines.StandardRego;
import rego4k.errors.RegoException;
import rego4k.evaluator.Evaluator;
import rego4k.evaluator.QueryResult;
import rego4k.full.StandardBuiltins;
import rego4k.impure.ImpureBuiltins;
import rego4k.partial.PartialResult;
import rego4k.re2.Re2Engine;
import rego4k.signing.verifier.Decision;
import rego4k.signing.verifier.Principal;
import rego4k.signing.verifier.Sha256;
import rego4k.signing.verifier.bundles.BundleName;
import rego4k.signing.verifier.inputs.SignedInput;
import rego4k.stdlib.PureBuiltins;
import rego4k.yaml.YamlBuiltins;
import rego4k.testing.Outcome;
import rego4k.testing.junit.RegoTests;
import rego4k.testing.reports.GoDuration;
import rego4k.values.Bool;
import rego4k.values.Num;
import rego4k.values.Obj;
import rego4k.values.Str;
import rego4k.values.Value;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every Java demonstration in {@code rego4k.examples.java}, including the JUnit 5
 * {@code @TestFactory} integration and bytecode assertions for the {@code @JvmInline} blockers.
 */
class JavaErgonomicsTest {
    private static final Path POLICIES = Path.of("src/main/kotlin/rego4k/examples/policies");
    private static final Path DATA_FILTERING = Path.of("src/main/kotlin/rego4k/examples/why/example.rego");
    private static final Path CERTIFICATES = Path.of("../../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates");
    private static final Instant FIXED_TIME = Instant.parse("2026-06-15T10:30:00Z");

    /**
     * Runs the Rego test suite through JUnit 5 from Java.
     */
    // example java-junit
    @TestFactory
    List<DynamicNode> regoTests() {
        Rego rego = StandardRego.create(Re2Engine.INSTANCE);
        return RegoTests.junit(rego, new File(POLICIES.toString()));
    }
    // example end

    @Test
    void engineQueriesCacheTracingAndErrors() throws IOException {
        Rego standard = EngineAndQueries.standardEngine();
        Rego.Policy policy = EngineAndQueries.compileDirectory(standard, POLICIES);
        Value viewerGets = ValuesAndJson.inputFromJavaCollections();
        Value viewerDeletes = Value.of(Map.of(
            "method", "DELETE",
            "user", Map.of("roles", List.of("viewer"))
        ));

        assertTrue(EngineAndQueries.checkAccess(POLICIES, viewerGets));
        assertTrue(EngineAndQueries.evaluateAllowed(policy, viewerGets));
        assertFalse(EngineAndQueries.evaluateAllowed(policy, viewerDeletes));
        assertEquals(
            Set.of("the user is not an admin"),
            EngineAndQueries.evaluateValue(policy, "data.authz.reasons", viewerGets).toJava()
        );

        List<String> explanation = EngineAndQueries.explainQuery(policy, "data.authz.allow", viewerDeletes);
        assertFalse(explanation.isEmpty());

        String filteringSource = Files.readString(DATA_FILTERING);
        Rego.Policy filteringPolicy = EngineAndQueries.compileString(standard, "example.rego", filteringSource);
        PartialResult partial = EngineAndQueries.partialEvaluate(
            filteringPolicy,
            "data.example.allow == true",
            Value.of(Map.of("user", "alice", "method", "GET")),
            List.of("input.document")
        );
        assertEquals(2, partial.queriesJson().size());

        List<String> printed = new ArrayList<>();
        Rego reproducible = EngineAndQueries.reproducibleEngine(FIXED_TIME, RegoCache.NONE);
        Rego.Policy clockPolicy = EngineAndQueries.compileString(
            reproducible,
            "clock.rego",
            "package clock\n\nhour := h if {\n  print(\"checking\")\n  h := time.clock([time.now_ns(), \"UTC\"])[0]\n}\n"
        );
        QueryResult result = EngineAndQueries.evaluatePreparedAt(
            clockPolicy,
            "data.clock.hour",
            null,
            FIXED_TIME,
            true,
            printed
        );
        assertEquals(List.of(List.of(new Num(10))), result.getExpressions());
        assertEquals(List.of("checking"), printed);
        assertEquals(FIXED_TIME, result.getProvided().getTime());
        assertFalse(result.getCalledImpureBuiltin());

        Budget limited = EngineAndQueries.limitedBudget(Duration.ofSeconds(2), 1_000_000L);
        assertEquals(Duration.ofSeconds(2), limited.getTimeLimit());
        assertEquals(1_000_000L, limited.getSteps());
        Budget timeOnly = new Budget(Duration.ofMillis(500));
        assertEquals(Duration.ofMillis(500), timeOnly.getTimeLimit());
        assertEquals(Long.MAX_VALUE, timeOnly.getSteps());
        Budget stepOnly = EngineAndQueries.stepBudget(100L);
        assertNull(stepOnly.getTimeLimit());
        assertEquals(100L, stepOnly.getSteps());
        assertNull(Budget.UNLIMITED.getTimeLimit());
        assertNull(new BudgetMeter(Budget.UNLIMITED).getRemainingTime());
        assertTrue(new BudgetMeter(new Budget(Duration.ofSeconds(1))).getRemainingTime().toNanos() > 0);

        CacheStatistics stats = EngineAndQueries.cacheStatistics(POLICIES);
        assertEquals(1L, stats.getMisses());
        assertEquals(1L, stats.getHits());

        List<String> parsedFiles = EngineAndQueries.decorateParser(POLICIES);
        assertTrue(parsedFiles.stream().anyMatch(f -> f.endsWith("authz.rego")));

        String errorSummary = EngineAndQueries.catchParseError("package broken\nallow if {");
        assertTrue(errorSummary.startsWith(RegoException.PARSE + ":"));
    }

    @Test
    void compileStringUsesCache() {
        LruCache cache = RegoCache.create(1024 * 1024, 10);
        Rego rego = EngineAndQueries.reproducibleEngine(FIXED_TIME, cache);
        String source = "package demo\n\nallow := true\n";

        Rego.Policy first = EngineAndQueries.compileString(rego, "demo.rego", source);
        Rego.Policy second = EngineAndQueries.compileString(rego, "demo.rego", source);
        assertSame(first.getCompiled(), second.getCompiled());
        assertEquals(1L, cache.getStatistics().getMisses());
        assertEquals(1L, cache.getStatistics().getHits());
    }

    @Test
    void buildersSupportAllOptions() {
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE);
        Builtins withMeta = builtins.plus(RegoKt.getMetadataBuiltins());
        Rego rego = Rego.builder(builtins)
            .compiler(Compiler.create(withMeta.getTypes(), builtins.getGenerative()))
            .evaluator(Evaluator.create())
            .runtime(Value.of(Map.of("env", "test")))
            .budget(Budget.ofSteps(10_000L))
            .build();
        Rego.Policy policy = rego.compile("demo.rego", "package demo\n\nx := data.v\n");
        List<Object> traced = new ArrayList<>();
        QueryResult result = policy.prepare("data.demo.x")
            .query()
            .data(Value.of(Map.of("v", 7)))
            .runtime(Obj.EMPTY)
            .tracer(traced::add)
            .impureCalls(ImpureCalls.LIVE)
            .budget(Budget.ofSteps(5_000L))
            .execute();
        assertEquals(List.of(List.of(new Num(7))), result.getExpressions());
        assertFalse(traced.isEmpty());
    }

    @Test
    void valuesPatternMatchingAndJson() {
        Value input = ValuesAndJson.inputFromJavaCollections();
        assertEquals("obj:3", ValuesAndJson.describe(input));

        Obj direct = ValuesAndJson.directValueConstruction();
        assertEquals("bool:true", ValuesAndJson.describe(direct.get("active")));
        assertEquals("num:10", ValuesAndJson.describe(direct.get("score")));
        assertEquals("arr:2", ValuesAndJson.describe(direct.get("tags")));
        assertEquals("null", ValuesAndJson.describe(direct.get("note")));
        assertEquals("str:hello", ValuesAndJson.describe(new Str("hello")));
        assertEquals("set:1", ValuesAndJson.describe(Value.of(Set.of("x"))));

        @SuppressWarnings("unchecked")
        Map<String, Object> plain = (Map<String, Object>) ValuesAndJson.toPlainJavaData(direct);
        assertEquals(Boolean.TRUE, plain.get("active"));
        assertEquals(0, BigDecimal.TEN.compareTo((BigDecimal) plain.get("score")));

        String json = "{\"method\":\"GET\",\"count\":3}";
        assertEquals("{\"count\":3,\"method\":\"GET\"}", ValuesAndJson.coreJsonRoundTrip(json));
        assertEquals("{\"count\":3,\"method\":\"GET\"}", ValuesAndJson.moshiRoundTrip(json));
    }

    @Test
    void customPureAndProvidedBuiltins() {
        Value greeting = CustomBuiltins.callPureBuiltin(Value.of(Map.of("name", "alice")));
        assertEquals(new Str("hello alice"), greeting);

        QueryResult openResult = CustomBuiltins.callProvidedBuiltin(FIXED_TIME);
        assertEquals(List.of(List.of(Bool.TRUE)), openResult.getExpressions());
        assertEquals(FIXED_TIME, openResult.getProvided().getTime());

        QueryResult closedResult = CustomBuiltins.callProvidedBuiltin(Instant.parse("2026-06-15T22:00:00Z"));
        assertEquals(List.of(), closedResult.getExpressions());

        QueryResult diceResult = CustomBuiltins.callImpureBuiltin();
        assertEquals(List.of(List.of(new Num(4))), diceResult.getExpressions());
        assertTrue(diceResult.getCalledImpureBuiltin());

        assertEquals("bob", CustomBuiltins.callInMemoryHttpSend());

        Builtins all = StandardBuiltins.stdlib(Re2Engine.INSTANCE);
        assertTrue(all.contains("http.send"));
        assertTrue(ImpureBuiltins.stdlib().contains("http.send"));
        assertTrue(YamlBuiltins.yaml().contains("yaml.unmarshal"));
    }

    @Test
    void bundlesAndLazySources() {
        Value input = ValuesAndJson.inputFromJavaCollections();
        BundlesAndLazySources.BundleSummary summary = BundlesAndLazySources.inspectBundle(POLICIES, input);
        assertTrue(summary.allowed());
        assertTrue(summary.archiveBytes() > 0);
        assertEquals(64, summary.hash().getHex().length());
        assertNull(summary.manifest());
        assertTrue(summary.shakenBuiltins().contains("equal"));

        BundlesAndLazySources.LazyEvaluation lazy = BundlesAndLazySources.evaluateLazyInput(POLICIES);
        assertEquals(List.of(List.of(Bool.TRUE)), lazy.recorded().getResult().getExpressions());
        assertEquals(0, lazy.unusedFieldLoads());
        assertFalse(lazy.recorded().getReads().compact().isEmpty());

        var source = BundlesAndLazySources.simpleSource();
        assertEquals("object:1", BundlesAndLazySources.describeNode(source, List.of()));
        assertEquals("complete:arr:2", BundlesAndLazySources.describeNode(source, List.of(new Str("items"))));
        assertEquals("absent", BundlesAndLazySources.describeNode(source, List.of(new Str("missing"))));
    }

    @Test
    void signingAndDecisionServer() throws IOException {
        Value input = ValuesAndJson.inputFromJavaCollections();
        Decision decision = SigningAndServer.signVerifyAndReproduce(POLICIES, CERTIFICATES, input, FIXED_TIME);
        assertEquals(Bool.TRUE, decision.getOutput());
        assertEquals(new Principal("https://login.example.com", "billing"), decision.getPrincipal());
        assertEquals(FIXED_TIME, decision.getTimestamp());
        assertEquals(new BundleName("billing"), decision.getBundle());
        assertEquals(Sha256.of(input), decision.getInput());
        assertEquals(64, decision.getPolicy().getHex().length());
        assertEquals(64, decision.getData().getHex().length());
        assertEquals(64, decision.getPolicySource().getHex().length());
        assertEquals("https://rego4k.dev/decision/v3", Decision.PREDICATE_TYPE);

        SignedInput signedInput = SigningAndServer.signAndVerifyInput(CERTIFICATES, input, FIXED_TIME);
        assertEquals(FIXED_TIME, signedInput.getClaim().getTimestamp());
        assertEquals(Sha256.of(input), signedInput.getClaim().getInput());

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        try {
            Response response = SigningAndServer.queryDecisionServer(
                POLICIES,
                "{\"input\":{\"method\":\"GET\",\"user\":{\"roles\":[\"viewer\"]}}}",
                scheduler
            );
            assertEquals(Status.OK, response.getStatus());
            assertTrue(response.bodyString().contains("\"result\":true"));
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void testRunnerAndEmbeddedToolchain() {
        TestingAndTools.TestRunSummary run = TestingAndTools.runRegoTests(POLICIES);
        assertFalse(run.results().isEmpty());
        assertTrue(run.results().stream().allMatch(r -> r.getOutcome() == Outcome.PASS));
        assertTrue(run.results().stream().allMatch(r -> !r.getElapsed().isNegative()));
        assertEquals("25ms", GoDuration.text(Duration.ofMillis(25)));
        assertTrue(run.report().contains("PASS"));

        assertTrue(TestingAndTools.evaluateWithToolchain(POLICIES, ValuesAndJson.inputFromJavaCollections()));
    }

    @Test
    void strictBuiltinErrorThrowsRegoException() {
        Rego rego = EngineAndQueries.standardEngine();
        Rego.Policy numbers = EngineAndQueries.compileString(
            rego,
            "numbers.rego",
            "package numbers\n\nn := to_number(input.text)\n"
        );
        RegoException thrown = assertThrows(
            RegoException.class,
            () -> EngineAndQueries.evaluatePreparedAt(
                numbers,
                "data.numbers.n",
                Value.of(Map.of("text", "twelve")),
                FIXED_TIME,
                true,
                new ArrayList<>()
            )
        );
        assertEquals(RegoException.BUILTIN, thrown.getCode());
    }
}
