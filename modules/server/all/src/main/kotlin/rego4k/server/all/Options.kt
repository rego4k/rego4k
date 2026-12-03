package rego4k.server.all

import rego4k.signing.verifier.bundles.BundleName
import java.io.File

/**
 * The command line of [main]:
 * `rego4k-server [--without=<module>]... [--key=<PEM> --chain=<PEM> --algorithm=<algorithm>] <bundle> <port> [<name>=<bundle> ...]`.
 * - [bundle] is the default bundle, and [bundles] are the other bundles by name: each a directory or a `.tar.gz` file.
 * - [without] names the modules that the server does not run: `docs`, `policies`, `signing`, `debugger` or `shaking`.
 * - [signing] is the private key, the certificate chain and the algorithm of the signed decisions. The module
 *   `signing` needs them.
 */
class Options(
    val bundle: File,
    val port: Int,
    val bundles: Map<BundleName, File>,
    val without: Set<String>,
    val signing: Signing?,
) {
    /** The files of the signing key: the private key, the certificate chain, and the name of the algorithm, for example `ES256`. */
    class Signing(val key: File, val chain: File, val algorithm: String)

    companion object {
        /** The modules of the server, in the order of the server. `docs` is first, so that it can read the descriptions of the others. */
        val MODULES = listOf("docs", "policies", "signing", "debugger", "shaking")

        const val USAGE = "usage: rego4k-server [--without=<module>]... [--key=<private key PEM> --chain=<certificate chain PEM> " +
            "--algorithm=<algorithm>] <bundle> <port> [<name>=<bundle> ...]"

        /** The options of the command line [args]. If they are not valid, this function throws an [IllegalArgumentException]. */
        fun parse(args: List<String>): Options {
            val (flags, positional) = args.partition { it.startsWith("--") }
            val values = flags.map { flag ->
                require('=' in flag) { "the option $flag has no value" }
                flag.removePrefix("--").substringBefore('=') to flag.substringAfter('=')
            }
            val without = values.filter { it.first == "without" }.map { it.second }.toSet()
            require(without.all { it in MODULES }) { "a module is one of $MODULES: $without" }
            val named = values.filter { it.first != "without" }.toMap()
            require(named.keys.all { it in setOf("key", "chain", "algorithm") }) { "an unknown option: ${named.keys}" }
            val signing = if (named.isEmpty()) null else Signing(
                File(named["key"] ?: throw IllegalArgumentException("the option --key is missing")),
                File(named["chain"] ?: throw IllegalArgumentException("the option --chain is missing")),
                named["algorithm"] ?: throw IllegalArgumentException("the option --algorithm is missing"),
            )
            require(signing != null || "signing" in without) { "the module signing needs --key, --chain and --algorithm, or give --without=signing" }
            require(positional.size >= 2 && positional.drop(2).all { '=' in it }) { "give the bundle, the port and the other bundles as <name>=<bundle>" }
            return Options(
                File(positional[0]),
                positional[1].toInt(),
                positional.drop(2).associate { BundleName(it.substringBefore('=')) to File(it.substringAfter('=')) },
                without,
                signing,
            )
        }
    }
}
