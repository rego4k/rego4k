package rego4k.examples.java;

import kotlin.Unit;
import org.http4k.core.Filter;
import org.http4k.core.Method;
import org.http4k.core.Request;
import org.http4k.core.Response;
import rego4k.Rego;
import rego4k.bundles.Bundle;
import rego4k.caches.RegoCache;
import rego4k.server.DecisionServer;
import rego4k.server.api.UnsafeBuiltins;
import rego4k.server.bundles.HostedBundles;
import rego4k.server.opa.OpaApi;
import rego4k.signing.algorithms.SignatureAlgorithm;
import rego4k.signing.signer.InputSigner;
import rego4k.signing.signer.ReproduceKt;
import rego4k.signing.signer.SigningKey;
import rego4k.signing.verifier.Decision;
import rego4k.signing.verifier.DecisionVerifier;
import rego4k.signing.verifier.Key;
import rego4k.signing.verifier.Query;
import rego4k.signing.verifier.Trust;
import rego4k.signing.verifier.inputs.SignedInput;
import rego4k.values.Value;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Demonstrates Java ergonomics for signed decisions, signed inputs, and the decision server.
 *
 * <p>Good: {@link DecisionVerifier} and {@link InputSigner} have {@code @JvmOverloads},
 * {@link Query.Entrypoint}, {@link Trust.Authorities}, {@link Trust.Keys}, {@link Key}, and
 * {@link SigningKey} have clean constructors, and {@link Decision#PREDICATE_TYPE} is a static field.
 *
 * <p>Bad (blockers): {@code DecisionSigner} has zero non-synthetic public constructors in bytecode
 * because its {@code bundleName} parameter is an {@code @JvmInline} value class, so Java cannot
 * construct a {@code DecisionSigner} at all (even though {@code DecisionSigner.sign} has
 * {@code @JvmOverloads}). On {@link Decision}, the getters for {@code policy}, {@code input},
 * {@code data}, {@code policySource}, and {@code bundle} are mangled with hyphens and uncallable
 * from Java. On {@link HostedBundles}, {@code reload}, {@code host}, {@code policy}, and
 * {@code DEFAULT} are mangled with hyphens, so Java can serve only a single default bundle.
 */
public final class SigningAndServer {
    private SigningAndServer() {
    }

    /**
     * Verifies a signed decision envelope with the root certificate and reproduces its evaluation.
     *
     * <p>Java cannot construct {@code DecisionSigner} directly to produce the envelope, so this
     * method verifies an envelope that another service (or Kotlin code) signed.
     */
    public static Decision verifyAndReproduce(
        String envelope,
        Path bundlePath,
        Path certificatesDir,
        Value input,
        Instant fixedTime
    ) throws IOException {
        String rootPem = Files.readString(certificatesDir.resolve("root.pem"));

        // Good: DecisionVerifier has @JvmOverloads, so 1 argument suffices.
        DecisionVerifier verifier = new DecisionVerifier(
            new Trust.Authorities(rootPem, SignatureAlgorithm.ES256)
        );
        Decision decision = verifier.verify(envelope);

        Rego rego = EngineAndQueries.reproducibleEngine(fixedTime, RegoCache.Companion.getNONE());
        Bundle bundle = Bundle.Companion.read(bundlePath);

        // Bad: Java cannot call decision.getPolicy(), decision.getInput(), decision.getData(),
        // decision.getPolicySource(), or decision.getBundle() because they are mangled with hyphens.
        // Java can still call ReproduceKt.reproduce, with all 6 positional arguments.
        ReproduceKt.reproduce(decision, bundle, rego, input, bundle.data(rego), Map.of());
        return decision;
    }

    /**
     * Signs an upstream input and verifies it.
     *
     * <p>Good: {@link InputSigner} has {@code @JvmOverloads} and {@link Trust.Keys} takes a normal
     * {@link Map}.
     */
    public static SignedInput signAndVerifyInput(
        Path certificatesDir,
        Value input,
        Instant fixedTime
    ) throws IOException {
        SigningKey upstreamKey = new SigningKey(
            "billing-2026",
            new Key(Files.readString(certificatesDir.resolve("leaf.key")), SignatureAlgorithm.ES256),
            null
        );
        Key upstreamPublicKey = new Key(
            Files.readString(certificatesDir.resolve("leaf.pem")),
            SignatureAlgorithm.ES256
        );
        String envelope = new InputSigner(upstreamKey, InstantSource.fixed(fixedTime))
            .sign(new Query.Entrypoint("authz/allow"), input);
        return SignedInput.Companion.verify(
            envelope,
            new Trust.Keys(Map.of("billing-2026", upstreamPublicKey))
        );
    }

    /**
     * Serves a single default bundle in memory through {@link DecisionServer} and {@link OpaApi}.
     *
     * <p>Bad: Java cannot pass named bundles to {@link HostedBundles} (because {@code BundleName}
     * has a private constructor), cannot call {@code reload}, {@code host}, or {@code policy}
     * (all mangled with hyphens), and must return {@link Unit#INSTANCE} in {@code reloadEvery}.
     */
    public static Response queryDecisionServer(Path bundlePath, String requestJson, ScheduledExecutorService scheduler) {
        Rego rego = EngineAndQueries.standardEngine();
        HostedBundles bundles = new HostedBundles(
            rego,
            () -> Bundle.Companion.read(bundlePath),
            Map.of()
        );
        bundles.reloadEvery(Duration.ofMinutes(5), scheduler, (bundleName, error) -> Unit.INSTANCE);

        Filter noOp = next -> next;
        DecisionServer server = new DecisionServer(
            noOp,
            List.of(OpaApi.INSTANCE.module(bundles, new UnsafeBuiltins()))
        );
        Request request = Request.Companion.create(
            Method.POST,
            "/v1/data/authz/allow",
            "HTTP/1.1"
        ).body(requestJson);
        return server.invoke(request);
    }
}
