package rego4k.server

import org.http4k.core.Filter
import org.http4k.core.with
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.decisions.Key
import rego4k.decisions.Principal
import rego4k.decisions.signing.SigningKey
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs a decision server on this computer, to try it:
 * `rego4k-server <bundle> <port> <private key PEM> <certificate chain PEM> <algorithm>`.
 * - The bundle is a directory or a `.tar.gz` file. The server reads it again each 30 s.
 * - The builtins are OPA's: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`. The server does not sign an impure decision.
 * - The server authenticates nobody. Each signed decision names the principal [UNAUTHENTICATED].
 *
 * In production, write a `main` that gives [DecisionServer] the authentication filter of the application.
 */
fun main(args: Array<String>) {
    if (args.size != 5) {
        System.err.println("usage: rego4k-server <bundle> <port> <private key PEM> <certificate chain PEM> <algorithm>")
        exitProcess(2)
    }
    val (bundle, port, key, chain, algorithm) = args
    val server = DecisionServer(
        { read(File(bundle)) },
        Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml),
        SigningKey("rego4k-server", Key(File(key).readText(), SignatureAlgorithm.of(algorithm)), File(chain).readText()),
        Filter { next -> { request -> next(request.with(DecisionServer.principal of UNAUTHENTICATED)) } },
    )
    Executors.newSingleThreadScheduledExecutor().scheduleWithFixedDelay(
        { runCatching { server.reload() }.onFailure { System.err.println("rego4k-server: the bundle was not reloaded: ${it.message}") } },
        30, 30, TimeUnit.SECONDS,
    )
    server.asServer(SunHttp(port.toInt())).start()
    println("rego4k-server: http://localhost:$port")
}

/** The principal of each request to the server of [main], which authenticates nobody. */
private val UNAUTHENTICATED = Principal("rego4k-server", "unauthenticated")

/** The bundle in [file]: a directory or a `.tar.gz` file. */
private fun read(file: File): Bundle = if (file.isDirectory) Bundle.read(file.toPath()) else file.inputStream().use { Bundle.read(it) }
