package rego4k.mutations

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.yaml.yaml
import java.io.File
import kotlin.random.Random

/** The queries and the modules of OPA's conformance suite, which `fetchOpaTests` puts in the directory `opa.tests.dir`. */
internal class SuiteSources {
    private val cases = File(System.getProperty("opa.tests.dir")).walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }
        .flatMap { file -> ((yaml.eval("yaml.unmarshal(input)", Str(file.readText())) as Obj)["cases"] as Arr).items }
        .map { it as Obj }.toList()
    val queries = cases.mapNotNull { (it["query"] as? Str)?.value }.distinct()
    val modules = cases.flatMap { (it["modules"] as? Arr)?.items.orEmpty() }.map { (it as Str).value }.distinct()

    private companion object {
        val yaml = Rego(Builtins.yaml).compileModules(emptyList())
    }
}

/** [source] with one random mutation: a deletion, an insertion or a replacement of a character, or a cut. */
internal fun mutate(source: String, random: Random): String {
    val at = random.nextInt(source.length + 1)
    val c = CHARACTERS[random.nextInt(CHARACTERS.length)]
    return when (random.nextInt(4)) {
        0 -> if (at < source.length) source.removeRange(at, at + 1) else source
        1 -> source.substring(0, at) + c + source.substring(at)
        2 -> if (at < source.length) source.substring(0, at) + c + source.substring(at + 1) else source + c
        else -> source.substring(0, at)
    }
}

/**
 * The characters that a mutation inserts: the characters of the tokens of Rego, some others, and the characters that
 * OPA's scanner rejects in each place (a null character) or after the start (a byte-order mark).
 */
private const val CHARACTERS = "{}[]()\$`\"\\|:=,.;\n\t x1_#-+*/%&<>!@é\u0000\uFEFF"
