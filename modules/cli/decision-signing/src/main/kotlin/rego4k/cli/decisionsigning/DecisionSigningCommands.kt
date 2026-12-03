package rego4k.cli.decisionsigning

import rego4k.Rego
import rego4k.cli.Command

/**
 * The commands of signed decisions, with the engine [rego]: `sign-decision`, `verify-decision`, `reproduce-decision`
 * and `sign-input`. Give [rego] the builtins that the policies need, for example OPA's builtins.
 */
fun decisionSigningCommands(rego: Rego): List<Command> = listOf(
    SignDecisionCommand(rego),
    VerifyDecisionCommand(),
    ReproduceDecisionCommand(rego),
    SignInputCommand(),
)
