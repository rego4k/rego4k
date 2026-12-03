package rego4k.cli.shaking

import rego4k.Rego
import rego4k.cli.Command

/**
 * The commands of tree shaking, with the engine [rego]: `shake`. Give [rego] the builtins that the policies need, for
 * example OPA's builtins. The parser also needs `yaml.unmarshal` for `# METADATA` blocks.
 */
fun shakingCommands(rego: Rego): List<Command> = listOf(ShakeCommand(rego))
