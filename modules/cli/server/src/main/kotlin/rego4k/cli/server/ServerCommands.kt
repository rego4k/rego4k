package rego4k.cli.server

import rego4k.Rego
import rego4k.cli.Command

/**
 * The commands of the decision server, with the engine [rego]: `run --server`. Give [rego] the builtins that the
 * policies need, and a `RegoCache`, so that a reload of a bundle that did not change does not compile it again.
 */
fun serverCommands(rego: Rego): List<Command> = listOf(RunCommand(rego))
