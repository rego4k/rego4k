package rego4k.cli.server

import rego4k.Rego
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.server.bundles.HostedBundles
import java.nio.file.NoSuchFileException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * `rego4k run --server [<path>...]`: it serves the policies of the paths with the decision server of
 * `modules/server`, as `opa run --server` does, with the engine [rego]. It has these flags of `opa run`:
 * - `-s`, `--server`: the server mode. rego4k has no REPL, so the command needs it.
 * - `-a`, `--addr`: the address, `localhost:8181` by default (see [Address]). The flag can occur one time.
 * - `-b`, `--bundle`: the paths are bundles (see [ServedBundles]).
 * - `-w`, `--watch`: the server reads the paths again each second, and serves the new policy if it compiles.
 * - `--skip-version-check`: it has no effect, because rego4k does not ask for its latest version.
 *
 * The other flags of `opa run` are errors: `not supported by rego4k: --<flag>`. The flags of rego4k's own modules are
 * in [ServerModules]. The flags of the budget of each evaluation are in [BudgetFlags].
 *
 * The command prints the URL of the server, and runs until the process stops. If its thread is interrupted, it stops
 * the server and gives 0. If a path cannot be read, or a policy does not compile, it prints `error: <reason>` and gives 1.
 */
class RunCommand(private val rego: Rego) : Command {
    override val name = "run"
    override val arguments = "--server [<path> [<path> [...]]]"
    override val flags = Flags(
        listOf(
            Flag("server", 's', FlagType.Bool),
            Flag("addr", 'a', FlagType.Text),
            Flag("bundle", 'b', FlagType.Bool),
            Flag("watch", 'w', FlagType.Bool),
            Flag("skip-version-check", null, FlagType.Bool),
        ) + ServerModules.flags + BudgetFlags.flags,
        Flags.unsupported(
            "--authentication", "--authorization", "--compatible", "-c, --config-file", "--diagnostic-addr", "--exclude-files-verify",
            "-f, --format", "--h2c", "-H, --history", "--ignore", "--log-format", "-l, --log-level", "--log-level-request",
            "--log-timestamp-format", "-m, --max-errors", "--min-tls-version", "--optimize-store-for-read-speed", "--pprof",
            "--ready-timeout", "--scope", "--set", "--set-file", "--shutdown-grace-period", "--shutdown-wait-period", "--signing-alg",
            "--skip-known-schema-check", "--skip-verify", "--tls-ca-cert-file", "--tls-cert-file", "--tls-cert-refresh-period",
            "--tls-cipher-suites", "--tls-private-key-file", "--unix-socket-perm", "--v0-compatible", "--verification-key",
            "--verification-key-id", "--watch-config",
        ),
    )

    override fun run(line: CommandLine, console: Console): Int {
        if (!line.bool("server")) throw UsageException("not supported by rego4k: run without --server. rego4k has no REPL")
        val addresses = line.texts("addr")
        if (addresses.size > 1) throw UsageException("rego4k listens on one address: give --addr one time")
        val address = Address.parse(addresses.singleOrNull() ?: Address.DEFAULT)
        val served = ServedBundles(line.arguments, line.bool("bundle"))
        val modules: ServerModules
        val bundles: HostedBundles
        try {
            modules = ServerModules(line)
            bundles = served.host(BudgetFlags.budgeted(rego, line))
        } catch (e: UsageException) {
            throw e
        } catch (e: NoSuchFileException) {
            console.err.println("error: no such file: ${e.message}")
            return 1
        } catch (e: Exception) {
            console.err.println("error: ${e.message}")
            return 1
        }
        val listener = address.serve(modules.server(bundles))
        console.out.println("rego4k: the server listens on ${addresses.singleOrNull() ?: Address.DEFAULT}")
        console.out.flush()
        val watcher = Executors.newSingleThreadScheduledExecutor()
        try {
            if (line.bool("watch")) {
                bundles.reloadEvery(Duration.ofSeconds(1), watcher) { name, e -> console.err.println("error: the bundle $name was not reloaded: ${e.message}") }
            }
            CountDownLatch(1).await()
        } catch (_: InterruptedException) {
            // The caller stops the server.
        } finally {
            watcher.shutdownNow()
            listener.stop(0)
        }
        return 0
    }
}
