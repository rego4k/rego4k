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
import rego4k.signing.signer.DecisionSigner;
import rego4k.signing.signer.InputSigner;
import rego4k.signing.signer.ReproduceKt;
import rego4k.signing.signer.SignedDecision;
import rego4k.signing.signer.SigningKey;
import rego4k.signing.verifier.Decision;
import rego4k.signing.verifier.DecisionVerifier;
import rego4k.signing.verifier.Key;
import rego4k.signing.verifier.Principal;
import rego4k.signing.verifier.Query;
import rego4k.signing.verifier.Sha256;
import rego4k.signing.verifier.Trust;
import rego4k.signing.verifier.bundles.BundleName;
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
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Demonstrates Java ergonomics for signed decisions, signed inputs, and the decision server.
 */
public final class SigningAndServer {
    private SigningAndServer() {
    }

    /**
     * Signs a decision in Java, verifies its envelope, reads its digests, and reproduces it.
     */
    public static Decision signVerifyAndReproduce(
        Path bundlePath,
        Path certificatesDir,
        Value input,
        Instant fixedTime
    ) throws IOException {
        Rego rego = EngineAndQueries.reproducibleEngine(fixedTime, RegoCache.Companion.getNONE());
        Bundle bundle = Bundle.Companion.read(bundlePath);
        String leafKeyPem = Files.readString(certificatesDir.resolve("leaf.key"));
        String chainPem = Files.readString(certificatesDir.resolve("leaf.pem"))
            + Files.readString(certificatesDir.resolve("intermediate.pem"));
        String rootPem = Files.readString(certificatesDir.resolve("root.pem"));

        SigningKey key = new SigningKey(
            "decisions-2026",
            new Key(leafKeyPem, SignatureAlgorithm.ES256),
            chainPem
        );
        DecisionSigner signer = new DecisionSigner(
            bundle,
            rego,
            key,
            false,
            new BundleName("billing"),
            false,
            Map.of(),
            Set.of("version", "commit"),
            false
        );
        SignedDecision signed = signer.sign(
            new Query.Entrypoint("authz/allow"),
            input,
            bundle.data(rego),
            new Principal("https://login.example.com", "billing")
        );

        DecisionVerifier verifier = new DecisionVerifier(
            new Trust.Authorities(rootPem, SignatureAlgorithm.ES256)
        );
        Decision decision = verifier.verify(signed.getEnvelope());
        ReproduceKt.reproduce(decision, bundle, rego, input, bundle.data(rego), Map.of());
        return decision;
    }

    /**
     * Signs an upstream input, verifies it, and checks it against the expected input digest.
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
        Query.Entrypoint entrypoint = new Query.Entrypoint("authz/allow");
        String envelope = new InputSigner(upstreamKey, InstantSource.fixed(fixedTime))
            .sign(entrypoint, input);
        SignedInput verified = SignedInput.Companion.verify(
            envelope,
            new Trust.Keys(Map.of("billing-2026", upstreamPublicKey))
        );
        verified.checkFor(Sha256.Companion.of(input), entrypoint);
        return verified;
    }

    /**
     * Serves a default bundle and a named bundle, reloads the default bundle, and queries the named bundle.
     */
    public static Response queryDecisionServer(Path bundlePath, String requestJson, ScheduledExecutorService scheduler) {
        Rego rego = EngineAndQueries.standardEngine();
        BundleName billing = new BundleName("billing");
        HostedBundles bundles = new HostedBundles(
            rego,
            () -> Bundle.Companion.read(bundlePath),
            Map.of(billing, () -> Bundle.Companion.read(bundlePath))
        );
        bundles.reload(HostedBundles.Companion.getDEFAULT());
        bundles.reloadEvery(Duration.ofMinutes(5), scheduler, (bundleName, error) -> Unit.INSTANCE);

        Filter noOp = next -> next;
        DecisionServer server = new DecisionServer(
            noOp,
            List.of(OpaApi.INSTANCE.module(bundles, new UnsafeBuiltins()))
        );
        Request request = Request.Companion.create(
            Method.POST,
            "/bundles/billing/v1/data/authz/allow",
            "HTTP/1.1"
        ).body(requestJson);
        return server.invoke(request);
    }
}
