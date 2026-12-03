package rego4k.demo

import java.nio.file.Path

/**
 * The options of the command line of the demo: `[<dir>] [--port <port>] [--host <host>]`.
 * - The [directory] holds the bundles in `bundles/` (see `DemoDirectory`). Without it, the demo shows its built-in
 *   bundles, read-only.
 * - The [port] is `--port`, or else the environment variable `PORT`, which Heroku sets, or else 8181.
 * - The [host] is the address that the server listens on. With a directory, the default is `localhost`, because the
 *   pages can change the files of the directory. Without a directory, the default is `0.0.0.0`, all the addresses.
 */
class Options(val directory: Path?, val port: Int, val host: String) {
    companion object {
        /**
         * The options in the [args], with the [environment] variables. If an argument is not correct, this function
         * throws an [IllegalArgumentException] with the usage.
         */
        fun parse(args: List<String>, environment: (String) -> String?): Options {
            var directory: Path? = null
            var port: Int? = null
            var host: String? = null
            val rest = args.iterator()
            for (arg in rest) {
                fun value() = if (rest.hasNext()) rest.next() else throw IllegalArgumentException("$arg needs a value. $USAGE")
                when {
                    arg == "--port" -> port = value().toIntOrNull() ?: throw IllegalArgumentException("--port needs a number. $USAGE")
                    arg == "--host" -> host = value()
                    arg.startsWith("--") || directory != null -> throw IllegalArgumentException("unknown argument $arg. $USAGE")
                    else -> directory = Path.of(arg)
                }
            }
            return Options(
                directory,
                port ?: environment("PORT")?.toInt() ?: 8181,
                host ?: if (directory == null) "0.0.0.0" else "localhost",
            )
        }

        private const val USAGE = "Usage: rego4k-demo [<dir>] [--port <port>] [--host <host>]"
    }
}
