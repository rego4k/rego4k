package rego4k.demo

import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Trust
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * The options of the command line of the demo: `[<dir>] [--port <port>] [--host <host>] [--upstream-key <key id>=<PEM file>]... [--upstream-algorithm <algorithm>]`.
 * - The [directory] holds the bundles in `bundles/` (see `DemoDirectory`). Without it, the demo shows its built-in
 *   bundles, read-only.
 * - The [port] is `--port`, or else the environment variable `PORT`, which Heroku sets, or else 8181.
 * - The [host] is the address that the server listens on. With a directory, the default is `localhost`, because the
 *   pages can change the files of the directory. Without a directory, the default is `0.0.0.0`, all the addresses.
 * - The [upstreams] are the keys of the upstream systems whose signed inputs the signed decisions accept, as
 *   `--upstream-key` and `--upstream-algorithm` of `rego4k run --server` give them. `--upstream-key` can occur more
 *   than one time. Without the flags, the environment variables `UPSTREAM_KEYS` (the values of `--upstream-key`,
 *   separated by spaces) and `UPSTREAM_ALGORITHM` give them, as Heroku gives its config vars. Without keys, [upstreams]
 *   is null, and the demo ignores a signed input.
 */
class Options(val directory: Path?, val port: Int, val host: String, val upstreams: Trust?) {
    companion object {
        /**
         * The options in the [args], with the [environment] variables. If an argument is not correct, or a key file
         * cannot be read, this function throws an [IllegalArgumentException] with the usage.
         */
        fun parse(args: List<String>, environment: (String) -> String?): Options {
            var directory: Path? = null
            var port: Int? = null
            var host: String? = null
            val keys = ArrayList<String>()
            var algorithm: String? = null
            val rest = args.iterator()
            for (arg in rest) {
                fun value() = if (rest.hasNext()) rest.next() else throw IllegalArgumentException("$arg needs a value. $USAGE")
                when {
                    arg == "--port" -> port = value().toIntOrNull() ?: throw IllegalArgumentException("--port needs a number. $USAGE")
                    arg == "--host" -> host = value()
                    arg == "--upstream-key" -> keys += value()
                    arg == "--upstream-algorithm" -> algorithm = value()
                    arg.startsWith("--") || directory != null -> throw IllegalArgumentException("unknown argument $arg. $USAGE")
                    else -> directory = Path.of(arg)
                }
            }
            if (keys.isEmpty() && algorithm == null) {
                environment("UPSTREAM_KEYS")?.split(' ')?.filter { it.isNotEmpty() }?.let(keys::addAll)
                algorithm = environment("UPSTREAM_ALGORITHM")
            }
            return Options(
                directory,
                port ?: environment("PORT")?.toInt() ?: 8181,
                host ?: if (directory == null) "0.0.0.0" else "localhost",
                upstreams(keys, algorithm),
            )
        }

        /** The trust of the upstream [keys] (`<key id>=<PEM file>`) with the [algorithm], or null if there are no keys. */
        private fun upstreams(keys: List<String>, algorithm: String?): Trust? {
            if (keys.isEmpty()) {
                if (algorithm != null) throw IllegalArgumentException("--upstream-algorithm needs --upstream-key. $USAGE")
                return null
            }
            val signatureAlgorithm = SignatureAlgorithm.entries.firstOrNull { it.name == algorithm }
                ?: throw IllegalArgumentException("--upstream-key needs --upstream-algorithm, one of ${SignatureAlgorithm.entries.joinToString(", ")}. $USAGE")
            return Trust.Keys(keys.associate { key ->
                if ('=' !in key) throw IllegalArgumentException("the value of --upstream-key is <key id>=<PEM file>: $key. $USAGE")
                val file = Path.of(key.substringAfter('='))
                val pem = try {
                    file.readText()
                } catch (e: IOException) {
                    throw IllegalArgumentException("cannot read the key file $file: $e")
                }
                key.substringBefore('=') to Key(pem, signatureAlgorithm)
            })
        }

        private const val USAGE = "Usage: rego4k-demo [<dir>] [--port <port>] [--host <host>] [--upstream-key <key id>=<PEM file>]... [--upstream-algorithm <algorithm>]"
    }
}
