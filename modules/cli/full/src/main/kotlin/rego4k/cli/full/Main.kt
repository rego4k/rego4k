package rego4k.cli.full

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.cli.decisionsigning.decisionSigningCommands
import rego4k.cli.opa.opaCommands
import rego4k.cli.server.serverCommands
import rego4k.cli.shaking.shakingCommands
import rego4k.debugger.server.DebugSession
import rego4k.debugger.server.FailedTest
import rego4k.debugger.server.SuiteSummary
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonWriter
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import rego4k.testing.Outcome
import rego4k.testing.TestResult
import rego4k.values.Obj
import kotlin.system.exitProcess

/**
 * `rego4k`: the command line with the commands of each module in `modules/cli`, with OPA's builtins
 * (`Builtins.stdlib(Re2Engine)`). For example `rego4k eval -d policies data.authz.allow`.
 * The engine has a `RegoCache`, so that the server compiles a bundle that did not change only one time.
 */
fun main(args: Array<String>) {
    val rego = Rego(Builtins.stdlib(Re2Engine), cache = RegoCache(maxBytes = CACHE_BYTES))
    val commands = opaCommands(rego, debugTests = ::debugTests) + decisionSigningCommands(rego) + shakingCommands(rego) + serverCommands(rego)
    exitProcess(Console.standard().use { Cli(commands).run(args.toList(), it) })
}

private fun debugTests(rego: Rego, bundle: Bundle, results: List<TestResult>) {
    val failed = results.filter { it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR }
    if (failed.isEmpty()) return
    val modules = bundle.modules.entries.sortedBy { it.key.value }.map { (name, file) -> SourceFile(name.value, file.source) }
    val data = if (bundle.dataFiles.isEmpty()) Obj.EMPTY else bundle.data(rego)
    val files = if (data == Obj.EMPTY) modules else modules + SourceFile(SourceFile.DATA_FILE, JsonWriter.write(data).toString())
    val summary = SuiteSummary(
        failed = failed.size,
        passed = results.count { it.outcome == Outcome.PASS },
        skipped = results.count { it.outcome == Outcome.SKIPPED },
    )
    DebugSession.debugSuite(rego, files, failed.map(FailedTest::from), summary)
}

private const val CACHE_BYTES = 64L * 1024 * 1024
