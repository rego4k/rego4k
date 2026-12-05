package rego4k.examples.java;

import org.http4k.core.Response;
import org.http4k.core.Status;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import rego4k.Rego;
import rego4k.RegoFile;
import rego4k.RegoFileName;
import rego4k.budgets.Budget;
import rego4k.bundles.Bundle;
import rego4k.caches.RegoCache;
import rego4k.caches.lru.CacheStatistics;
import rego4k.caches.lru.LruCache;
import rego4k.errors.RegoException;
import rego4k.evaluator.QueryResult;
import rego4k.examples.docs.signing.SignaturesKt;
import rego4k.partial.PartialResult;
import rego4k.server.bundles.HostedBundles;
import rego4k.signing.signer.DecisionSigner;
import rego4k.signing.signer.SignedDecision;
import rego4k.signing.verifier.Decision;
import rego4k.signing.verifier.Principal;
import rego4k.signing.verifier.inputs.InputClaim;
import rego4k.signing.verifier.inputs.SignedInput;
import rego4k.testing.Outcome;
import rego4k.testing.junit.RegoTests;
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
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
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
     * Good: {@code RegoTests.INSTANCE.junit} returns {@code List<DynamicNode>}, so JUnit 5 runs
     * Rego tests directly from a Java test class.
     */
    @TestFactory
    List<DynamicNode> regoTestsRunDirectlyFromJavaJunit() {
        return RegoTests.INSTANCE.junit(EngineAndQueries.standardEngine(), new File(POLICIES.toString()));
    }

    @Test
    void engineQueriesCacheTracingAndErrors() throws IOException {
        Rego standard = EngineAndQueries.standardEngine();
        Rego.Policy policy = EngineAndQueries.compileDirectory(standard, POLICIES);
        Value viewerGets = ValuesAndJson.inputFromJavaCollections();
        Value viewerDeletes = Value.Companion.of(Map.of(
            "method", "DELETE",
            "user", Map.of("roles", List.of("viewer"))
        ));

        assertTrue(EngineAndQueries.evaluateAllowed(policy, viewerGets));
        assertFalse(EngineAndQueries.evaluateAllowed(policy, viewerDeletes));
        assertEquals(
            Set.of("the user is not an admin"),
            EngineAndQueries.evaluateValue(policy, "data.authz.reasons", viewerGets).toKotlin()
        );

        List<String> explanation = EngineAndQueries.explainQuery(policy, "data.authz.allow", viewerDeletes);
        assertFalse(explanation.isEmpty());

        String filteringSource = Files.readString(DATA_FILTERING);
        Rego.Policy filteringPolicy = EngineAndQueries.compileStringBypassingCache(standard, "example.rego", filteringSource);
        PartialResult partial = EngineAndQueries.partialEvaluate(
            filteringPolicy,
            "data.example.allow == true",
            Value.Companion.of(Map.of("user", "alice", "method", "GET")),
            List.of("input.document")
        );
        assertEquals(2, partial.queriesJson().size());

        List<String> printed = new ArrayList<>();
        Rego reproducible = EngineAndQueries.reproducibleEngine(FIXED_TIME, RegoCache.Companion.getNONE());
        Rego.Policy clockPolicy = EngineAndQueries.compileStringBypassingCache(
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

        Budget unlimited = EngineAndQueries.unlimitedBudgetOnly();
        assertEquals(Budget.Companion.getUNLIMITED(), unlimited);

        CacheStatistics stats = EngineAndQueries.cacheStatistics(POLICIES);
        assertEquals(1L, stats.getMisses());
        assertEquals(1L, stats.getHits());

        List<String> parsedFiles = EngineAndQueries.decorateParser(POLICIES);
        assertTrue(parsedFiles.stream().anyMatch(f -> f.endsWith("authz.rego")));

        String errorSummary = EngineAndQueries.catchParseError("package broken\nallow if {");
        assertTrue(errorSummary.startsWith(RegoException.PARSE + ":"));
    }

    @Test
    void compileModulesBypassesCacheWhileBundleWorkaroundUsesIt() {
        LruCache cache = RegoCache.Companion.invoke(1024 * 1024, 10, InstantSource.system());
        Rego rego = EngineAndQueries.reproducibleEngine(FIXED_TIME, cache);
        String source = "package demo\n\nallow := true\n";

        Rego.Policy firstBypass = EngineAndQueries.compileStringBypassingCache(rego, "demo.rego", source);
        Rego.Policy secondBypass = EngineAndQueries.compileStringBypassingCache(rego, "demo.rego", source);
        assertNotSame(firstBypass.getCompiled(), secondBypass.getCompiled());
        assertEquals(0L, cache.getStatistics().getHits());
        assertEquals(0L, cache.getStatistics().getMisses());

        Rego.Policy firstCached = EngineAndQueries.compileStringWithCacheViaBundle(rego, "demo.rego", source);
        Rego.Policy secondCached = EngineAndQueries.compileStringWithCacheViaBundle(rego, "demo.rego", source);
        assertSame(firstCached.getCompiled(), secondCached.getCompiled());
        assertEquals(1L, cache.getStatistics().getMisses());
        assertEquals(1L, cache.getStatistics().getHits());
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
        assertEquals("set:1", ValuesAndJson.describe(Value.Companion.of(Set.of("x"))));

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
        Value greeting = CustomBuiltins.callPureBuiltin(Value.Companion.of(Map.of("name", "alice")));
        assertEquals(new Str("hello alice"), greeting);

        QueryResult openResult = CustomBuiltins.callProvidedBuiltin(FIXED_TIME);
        assertEquals(List.of(List.of(Bool.Companion.getTRUE())), openResult.getExpressions());
        assertEquals(FIXED_TIME, openResult.getProvided().getTime());

        QueryResult closedResult = CustomBuiltins.callProvidedBuiltin(Instant.parse("2026-06-15T22:00:00Z"));
        assertEquals(List.of(), closedResult.getExpressions());
    }

    @Test
    void bundlesAndLazySources() {
        Value input = ValuesAndJson.inputFromJavaCollections();
        BundlesAndLazySources.BundleSummary summary = BundlesAndLazySources.inspectBundle(POLICIES, input);
        assertTrue(summary.allowed());
        assertTrue(summary.archiveBytes() > 0);
        assertEquals(64, summary.hash().length());
        assertTrue(summary.shakenBuiltins().contains("equal"));

        BundlesAndLazySources.LazyEvaluation lazy = BundlesAndLazySources.evaluateLazyInput(POLICIES);
        assertEquals(List.of(List.of(Bool.Companion.getTRUE())), lazy.recorded().getResult().getExpressions());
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
        // Java cannot construct DecisionSigner, so the Kotlin example signs the envelope first.
        SignedDecision signed = SignaturesKt.signedDecision(input, InstantSource.fixed(FIXED_TIME));
        Decision decision = SigningAndServer.verifyAndReproduce(
            signed.getEnvelope(),
            POLICIES,
            CERTIFICATES,
            input,
            FIXED_TIME
        );
        assertEquals(Bool.Companion.getTRUE(), decision.getOutput());
        assertEquals(new Principal("https://login.example.com", "billing"), decision.getPrincipal());
        assertEquals(FIXED_TIME, decision.getTimestamp());
        assertEquals("https://rego4k.dev/decision/v3", Decision.PREDICATE_TYPE);

        SignedInput signedInput = SigningAndServer.signAndVerifyInput(CERTIFICATES, input, FIXED_TIME);
        assertEquals(FIXED_TIME, signedInput.getClaim().getTimestamp());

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
        assertTrue(run.report().contains("PASS"));

        assertTrue(TestingAndTools.evaluateWithToolchain(POLICIES, ValuesAndJson.inputFromJavaCollections()));
    }

    /**
     * Proves via reflection that the {@code @JvmInline} value classes make several public APIs
     * uncallable from Java without internal markers or impossible due to hyphen-mangled names.
     */
    @Test
    void valueClassBlockersAreUncallableInBytecode() {
        // RegoFileName and RegoFile have no public constructors.
        assertEquals(0, RegoFileName.class.getConstructors().length);
        assertEquals(0, RegoFile.class.getConstructors().length);

        // Budget has no non-synthetic public constructor with parameters, and Budget.time is mangled.
        long budgetParameterizedConstructors = Arrays.stream(Budget.class.getConstructors())
            .filter(c -> !c.isSynthetic() && c.getParameterCount() > 0)
            .count();
        assertEquals(0L, budgetParameterizedConstructors);
        assertTrue(hasMangledMethod(Budget.class, "getTime-"));

        // DecisionSigner has zero non-synthetic public constructors, so Java cannot instantiate it.
        long decisionSignerConstructors = Arrays.stream(DecisionSigner.class.getConstructors())
            .filter(c -> !c.isSynthetic())
            .count();
        assertEquals(0L, decisionSignerConstructors);

        // Decision and SignedInput hash/bundle methods are mangled with hyphens.
        assertTrue(hasMangledMethod(Decision.class, "getPolicy-"));
        assertTrue(hasMangledMethod(Decision.class, "getInput-"));
        assertTrue(hasMangledMethod(Decision.class, "getData-"));
        assertTrue(hasMangledMethod(Decision.class, "getPolicySource-"));
        assertTrue(hasMangledMethod(Decision.class, "getBundle-"));
        assertTrue(hasMangledMethod(SignedInput.class, "checkFor-"));
        assertTrue(hasMangledMethod(InputClaim.class, "getInput-"));

        // HostedBundles multi-bundle and reload operations are mangled with hyphens.
        assertTrue(hasMangledMethod(HostedBundles.class, "reload-"));
        assertTrue(hasMangledMethod(HostedBundles.class, "host-"));
        assertTrue(hasMangledMethod(HostedBundles.class, "policy-"));
        assertTrue(hasMangledMethod(HostedBundles.Companion.class, "getDEFAULT-"));

        // Bundle.manifest getter is mangled with a hyphen.
        assertTrue(hasMangledMethod(Bundle.class, "getManifest-"));

        // RegoException on strict builtin error still works when all 10 args are passed.
        Rego rego = EngineAndQueries.standardEngine();
        Rego.Policy numbers = EngineAndQueries.compileStringBypassingCache(
            rego,
            "numbers.rego",
            "package numbers\n\nn := to_number(input.text)\n"
        );
        RegoException thrown = assertThrows(
            RegoException.class,
            () -> EngineAndQueries.evaluatePreparedAt(
                numbers,
                "data.numbers.n",
                Value.Companion.of(Map.of("text", "twelve")),
                FIXED_TIME,
                true,
                new ArrayList<>()
            )
        );
        assertEquals(RegoException.BUILTIN, thrown.getCode());
    }

    private static boolean hasMangledMethod(Class<?> type, String prefix) {
        return Arrays.stream(type.getDeclaredMethods()).anyMatch(m -> m.getName().startsWith(prefix));
    }
}
