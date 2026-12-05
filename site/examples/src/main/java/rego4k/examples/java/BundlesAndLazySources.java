package rego4k.examples.java;

import kotlin.jvm.functions.Function0;
import rego4k.Recorded;
import rego4k.Rego;
import rego4k.budgets.Budget;
import rego4k.builtins.contexts.ImpureCalls;
import rego4k.builtins.contexts.PrintHook;
import rego4k.bundles.Bundle;
import rego4k.bundles.files.Manifest;
import rego4k.bundles.hashing.BundleHash;
import rego4k.bundles.hashing.HashKt;
import rego4k.bundles.hashing.RevisionHashTreatment;
import rego4k.bundles.shaking.ShakeKt;
import rego4k.bundles.shaking.ShakenBundle;
import rego4k.bundles.shaking.WasmModules;
import rego4k.sources.Node;
import rego4k.sources.Source;
import rego4k.sources.ValueSource;
import rego4k.sources.builders.FieldsSource;
import rego4k.values.Arr;
import rego4k.values.Obj;
import rego4k.values.Str;
import rego4k.values.Value;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demonstrates Java ergonomics for OPA bundles, tree shaking, hashing, and lazy {@link Source}s.
 *
 * <p>Good: {@code Bundle.Companion.read(Path)}, {@code compile}, {@code data}, and {@code write}
 * work with standard JDK types. {@link Source} is a functional interface, and {@link Node} is a
 * JVM sealed interface that supports Java 21 exhaustive {@code switch}.
 *
 * <p>Bad: {@link ShakeKt#shake} is a top-level extension function that loses varargs and requires
 * {@code WasmModules.Companion.getDROP()}, {@link HashKt#hash} returns a raw {@link String} because
 * {@code BundleHash} is a {@code @JvmInline} value class, {@code bundle.getManifest-D1fIvnc()} is
 * mangled and uncallable from Java, {@code ObjectSource} is Kotlin-delegate-only, and
 * {@link FieldsSource} takes Kotlin {@link Function0} instead of {@code java.util.function.Supplier}.
 */
public final class BundlesAndLazySources {
    private BundlesAndLazySources() {
    }

    /**
     * Reads, compiles, evaluates, writes, shakes, and hashes a bundle from Java.
     */
    public static BundleSummary inspectBundle(Path bundlePath, Value input) {
        Rego rego = EngineAndQueries.standardEngine();
        Bundle bundle = Bundle.Companion.read(bundlePath);
        Rego.Policy policy = bundle.compile(rego);
        Obj data = bundle.data(rego);
        boolean allowed = policy.allowed("data.authz.allow", input, data);

        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        bundle.write(archive);

        BundleHash hash = HashKt.hash(bundle, RevisionHashTreatment.EXCLUDED);
        Manifest manifest = bundle.getManifest();

        // ShakeKt.shake loses Java varargs because wasmModules follows vararg entrypoints.
        ShakenBundle shaken = ShakeKt.shake(
            bundle,
            rego,
            new String[]{"authz/allow"},
            WasmModules.Companion.getDROP()
        );
        return new BundleSummary(allowed, archive.size(), hash, manifest, shaken.getBuiltins());
    }

    /**
     * Evaluates a policy with a lazy {@link FieldsSource} and records only the fields that the
     * policy reads.
     *
     * <p>Good: unused fields never run their supplier, and {@link Source} accepts a Java lambda.
     * Bad: {@link FieldsSource} requires {@link Function0} instead of {@code Supplier},
     * {@code ObjectSource} cannot be used from Java, and {@code Prepared.recorded} requires all 4
     * positional arguments including a Kotlin {@code Function2}.
     */
    public static LazyEvaluation evaluateLazyInput(Path bundlePath) {
        Rego rego = EngineAndQueries.standardEngine();
        Rego.Policy policy = Bundle.Companion.read(bundlePath).compile(rego);
        AtomicInteger unusedFieldLoads = new AtomicInteger();

        Map<String, Function0<Source>> fields = Map.of(
            "method", () -> new ValueSource(new Str("GET")),
            "user", () -> new ValueSource(Value.Companion.of(Map.of("roles", List.of("viewer")))),
            "expensiveAuditProfile", () -> {
                unusedFieldLoads.incrementAndGet();
                return new ValueSource(new Str("never-loaded"));
            }
        );
        Source input = new FieldsSource(fields);

        Rego.Policy.Prepared prepared = policy.prepare("data.authz.allow");
        Recorded recorded = prepared.recorded(
            input,
            Obj.Companion.getEMPTY(),
            Map.of(),
            (lazyInput, lazyData) -> prepared.result(
                lazyInput,
                lazyData,
                false,
                Instant.EPOCH,
                ZoneId.of("UTC"),
                Obj.Companion.getEMPTY(),
                null,
                ImpureCalls.Companion.getLIVE(),
                PrintHook.Companion.getNONE(),
                Budget.Companion.getUNLIMITED()
            )
        );
        return new LazyEvaluation(recorded, unusedFieldLoads.get());
    }

    /**
     * Inspects a {@link Node} from a custom {@link Source} with Java 21 exhaustive {@code switch}.
     *
     * <p>Good: {@link Source} is a SAM interface and {@link Node} is a real JVM sealed interface.
     */
    public static String describeNode(Source source, List<Value> path) {
        Node node = source.node(path);
        return switch (node) {
            case Node.Absent ignored -> "absent";
            case Node.Complete c -> "complete:" + ValuesAndJson.describe(c.getValue());
            case Node.Object o -> "object:" + o.getKeys().invoke().size();
            case Node.Array a -> "array:" + a.getSize().invoke();
            case Node.Recovered r -> "recovered:" + r.getNode().getClass().getSimpleName();
        };
    }

    /**
     * Builds a minimal custom {@link Source} as a Java lambda.
     */
    public static Source simpleSource() {
        return path -> {
            if (path.isEmpty()) {
                return new Node.Object(() -> Set.of(new Str("items")));
            }
            if (path.size() == 1 && path.get(0).equals(new Str("items"))) {
                return new Node.Complete(new Arr(new Str("one"), new Str("two")));
            }
            return Node.Absent.INSTANCE;
        };
    }

    /** Summary of the bundle operations. */
    public record BundleSummary(boolean allowed, int archiveBytes, BundleHash hash, Manifest manifest, Set<String> shakenBuiltins) {
    }

    /** Result of a lazy evaluation and how many times the unused field was loaded. */
    public record LazyEvaluation(Recorded recorded, int unusedFieldLoads) {
    }
}
