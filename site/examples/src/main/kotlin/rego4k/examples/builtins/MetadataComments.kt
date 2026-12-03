package rego4k.examples.builtins

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser
import rego4k.stdlib.stdlib

/** An engine whose parser reads each `# METADATA` block as comments, so that it needs no YAML. */
fun metadataAsComments(): Rego {
    // example metadata-comments
    val rego = Rego(Builtins.stdlib, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))
    // example end
    return rego
}
