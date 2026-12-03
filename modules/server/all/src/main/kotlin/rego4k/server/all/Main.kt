package rego4k.server.all

import org.http4k.core.Filter
import org.http4k.core.with
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.signer.SigningKey
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.server.DecisionServer
import rego4k.server.ServerModule
import rego4k.server.debugger.DebuggerModule
import rego4k.server.docs.ApiDocs
import rego4k.server.opa.OpaApi
import rego4k.server.bundles.HostedBundles
import rego4k.server.shaking.TreeShaking
import rego4k.server.signing.SignedDecisions
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.File
import java.time.Duration
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/**
 * Runs the decision server with all its modules on this computer, to try it. See [Options] for the command line.
 * - The modules are `docs` (the page of the OpenAPI descriptions at `/openapi`), `policies` (OPA's REST API), `signing`
 *   (the signed decisions), `debugger` (the debugger below `/debugger`) and `shaking` (the dry run of tree shaking at
 *   `/v1/shaking`, and its page below `/shaking`). `--without=<module>` turns a module off.
 * - The first bundle is the default bundle. The server reads each bundle again each 30 s. A bundle that fails keeps its policy.
 * - The builtins are OPA's: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`. The server does not sign an impure decision.
 * - One `Rego` with a `RegoCache` compiles all the bundles.
 * - The server authenticates nobody. Each signed decision names the principal [UNAUTHENTICATED].
 *
 * In production, write a `main` that gives [DecisionServer] the authentication filter of the application.
 */
fun main(args: Array<String>) {
    val options = try {
        Options.parse(args.toList())
    } catch (e: IllegalArgumentException) {
        System.err.println("rego4k-server: ${e.message}\n${Options.USAGE}")
        exitProcess(2)
    }
    val bundles = HostedBundles(
        Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml, cache = RegoCache(CACHE_BYTES, CACHED_POLICIES)),
        { read(options.bundle) },
        options.bundles.mapValues { (_, file) -> { read(file) } },
    )
    bundles.reloadEvery(Duration.ofSeconds(30), Executors.newSingleThreadScheduledExecutor()) { name, e ->
        System.err.println("rego4k-server: the bundle $name was not reloaded: ${e.message}")
    }
    server(options, bundles).asServer(SunHttp(options.port)).start()
    println("rego4k-server: http://localhost:${options.port}")
}

/** The server of the [options], with the [bundles], and the principal [UNAUTHENTICATED] for each request. */
fun server(options: Options, bundles: HostedBundles): DecisionServer {
    val descriptions = listOf("/openapi.json") + if ("debugger" in options.without) emptyList() else listOf("/debugger/openapi.json")
    val modules = mapOf<String, () -> ServerModule>(
        "docs" to { ApiDocs.module(descriptions) },
        "policies" to { OpaApi.module(bundles) },
        "signing" to { SignedDecisions.module(bundles, signingKey(options.signing!!)) },
        "debugger" to { DebuggerModule.module(bundles) },
        "shaking" to { TreeShaking.module(bundles) },
    )
    val authentication = Filter { next -> { request -> next(request.with(SignedDecisions.principal of UNAUTHENTICATED)) } }
    return DecisionServer(authentication, Options.MODULES.filter { it !in options.without }.map { modules.getValue(it)() })
}

private fun signingKey(signing: Options.Signing) =
    SigningKey("rego4k-server", Key(signing.key.readText(), SignatureAlgorithm.of(signing.algorithm)), signing.chain.readText())

/** The principal of each request to the server of [main], which authenticates nobody. */
private val UNAUTHENTICATED = Principal("rego4k-server", "unauthenticated")

private const val CACHE_BYTES = 64L * 1024 * 1024
private const val CACHED_POLICIES = 256

/** The bundle in [file]: a directory or a `.tar.gz` file. */
private fun read(file: File): Bundle = if (file.isDirectory) Bundle.read(file.toPath()) else file.inputStream().use { Bundle.read(it) }
