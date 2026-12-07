package rego4k.cli.opa

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.cli.Command
import rego4k.cli.opa.builds.BuildCommand
import rego4k.cli.opa.check.CheckCommand
import rego4k.cli.opa.eval.EvalCommand
import rego4k.cli.opa.fmt.FmtCommand
import rego4k.cli.opa.parse.ParseCommand
import rego4k.cli.opa.test.TestCommand
import rego4k.opa.Toolchain
import rego4k.opa.embedded.embedded
import rego4k.testing.TestResult

/**
 * The commands of `opa` that rego4k shares with OPA, with the engine [rego]: `eval`, `check`, `fmt`, `parse`, `test` and
 * `build`. Give [rego] the builtins that the policies need, for example OPA's builtins. If [debugTests] is given,
 * `test --debug` calls it once after the suite finishes when any test fails or errors.
 */
@JvmOverloads
fun opaCommands(rego: Rego, debugTests: ((Rego, Bundle, List<TestResult>) -> Unit)? = null): List<Command> {
    val toolchain = Toolchain.embedded(rego)
    return listOf(
        EvalCommand(rego),
        CheckCommand(rego, toolchain),
        FmtCommand(toolchain),
        ParseCommand(toolchain),
        TestCommand(rego, debugTests),
        BuildCommand(rego, toolchain),
    )
}
