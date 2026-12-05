package rego4k.examples.java;

import rego4k.Recorded;
import rego4k.Rego;
import rego4k.bundles.Bundle;
import rego4k.bundles.files.Manifest;
import rego4k.bundles.hashing.BundleHash;
import rego4k.bundles.hashing.BundleHashing;
import rego4k.bundles.hashing.RevisionHashTreatment;
import rego4k.bundles.shaking.BundleShaking;
import rego4k.bundles.shaking.ShakenBundle;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Demonstrates Java ergonomics for OPA bundles, tree shaking, hashing, and lazy {@link Source}s.
 */
public final class BundlesAndLazySources {
    private BundlesAndLazySources() {
    }

    /**
     * Reads, compiles, evaluates, writes, shakes, and hashes a bundle from Java.
     */
    public static BundleSummary inspectBundle(Path bundlePath, Value input) {
        Rego rego = EngineAndQueries.standardEngine();
        // example java-bundles
        Bundle bundle = Bundle.read(bundlePath);
        Rego.Policy policy = bundle.compile(rego);
        Obj data = bundle.data(rego);
        boolean allowed = policy.allowed("data.authz.allow", input, data);

        BundleHash hash = BundleHashing.hash(
            bundle,
            RevisionHashTreatment.EXCLUDED
        );
        ShakenBundle shaken = BundleShaking.shake(bundle, rego, "authz/allow");
        // example end

        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        bundle.write(archive);
        Manifest manifest = bundle.getManifest();
        return new BundleSummary(allowed, archive.size(), hash, manifest, shaken.getBuiltins());
    }

    /**
     * Evaluates a policy with a lazy {@link FieldsSource} and records only the fields that the
     * policy reads.
     */
    public static LazyEvaluation evaluateLazyInput(Path bundlePath) {
        Rego rego = EngineAndQueries.standardEngine();
        Rego.Policy policy = Bundle.read(bundlePath).compile(rego);
        AtomicInteger unusedFieldLoads = new AtomicInteger();

        Map<String, Supplier<Source>> fields = Map.of(
            "method", () -> new ValueSource(new Str("GET")),
            "user", () -> new ValueSource(Value.of(Map.of("roles", List.of("viewer")))),
            "expensiveAuditProfile", () -> {
                unusedFieldLoads.incrementAndGet();
                return new ValueSource(new Str("never-loaded"));
            }
        );
        Source input = FieldsSource.of(fields);

        Recorded recorded = policy.prepare("data.authz.allow").recorded(input);
        return new LazyEvaluation(recorded, unusedFieldLoads.get());
    }

    /**
     * Inspects a {@link Node} from a custom {@link Source} with Java 21 exhaustive {@code switch}.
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
