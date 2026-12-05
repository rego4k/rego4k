package rego4k.fuzz.shaking

import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.bundles.shaking.ShakenBundle
import rego4k.bundles.shaking.shake
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyFault
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.generation.Module
import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.generation.Rule
import rego4k.fuzz.generation.name
import rego4k.fuzz.generation.render
import rego4k.fuzz.generation.ruleNames
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Verdict
import java.io.ByteArrayOutputStream

/**
 * A change to the rules and the data that the entrypoint cannot reach does not change the bytes, the hash or the builtins
 * of the shaken bundle. See [withOtherUnreachableCode] for the change.
 */
class UnreachableCode(private val programs: Programs) : PolicyTarget {
    override val name = "shaking/unreachable-code"
    override val code = SHAKING
    override val gateCount = 1500

    override fun cases(seed: Long, index: Int) =
        // The change writes the base data again, so the first program has the same form of the data.
        listOf(PolicyCase.of("g$seed-$index/unreachable", programs.withEntrypoint(seed, index).let { it.copy(data = Json.parse(it.data).text()) }))

    override fun examiner() = Examiner<PolicyCase> { case ->
        val changed = withOtherUnreachableCode(case.program!!).case(case.name)
        val before = case.case.bundle() ?: return@Examiner DOES_NOT_COMPILE
        val after = changed.bundle() ?: return@Examiner Verdict.Skipped("the changed program does not compile")
        val expected = text(before.shake(REGO, ENTRYPOINT))
        val actual = text(after.shake(REGO, ENTRYPOINT))
        if (expected == actual) Verdict.Holds
        else PolicyFault("BYTES", "BYTES", changed, "the program before the change: $expected", "the changed program gives: $actual")
    }
}

/** The files of a [shaken] bundle, the bytes of its archive, its hash and its builtins, as text. */
fun text(shaken: ShakenBundle): String {
    val files = shaken.bundle.files().joinToString("") { (path, bytes) -> "\n$path:\n${String(bytes)}" }
    val archive = ByteArrayOutputStream().also(shaken.bundle::write).toByteArray()
    return "$files\narchive ${archive.contentHashCode()}, hash ${shaken.bundle.hash(RevisionHashTreatment.INCLUDED)}, builtins ${shaken.builtins}"
}

/**
 * The [program] with other rules and data that its query cannot reach. It finds them by the names in the text of the
 * program, not with the code of tree shaking:
 * - A rule is unreachable if the text of the reachable rules does not have its name: `q`, `r0`, `r1`, ... A value with such a
 *   text only makes more rules reachable than there are. An unreachable rule becomes a constant.
 * - Each module gets an import, and a function at its start and at its end. There is also a new module.
 * - If the reachable text has no `data.d`, this document becomes a string. There is also a new document.
 */
fun withOtherUnreachableCode(program: Program): Program {
    val reachable = reachableText(program)
    val names = ruleNames(reachable)
    val modules = program.modules.filter { it.rules.isNotEmpty() }.map { module ->
        val (kept, unreachable) = module.rules.partition { it.name in names }
        val constants = unreachable.map { it.name }.distinct().map { Rule("$it := \"changed\"", null) }
        module.copy(
            imports = module.imports + "data.unrelated as other",
            rules = listOf(Rule("# A comment.\nbefore(x) := other.extra[x]", null)) + kept + constants + Rule("# METADATA\n# title: After\nafter(x) := upper(x)", null),
        )
    }
    val documents = (Json.parse(program.data) as Json.Object).members.mapValues { (name, document) ->
        if (name == "d" && "data.d" !in reachable) Json.Text("changed") else document
    }
    return program.copy(
        modules = modules + Module("unrelated", emptyList(), listOf(Rule("extra contains \"x\"", null))),
        data = Json.Object(documents + ("unrelated_data" to Json.Text("new"))).text(),
    )
}

/** The text of the query and of all the rules that it can reach. */
private fun reachableText(program: Program): String {
    val rules = program.modules.flatMap { it.rules }
    var text = render(program.query)
    while (true) {
        val names = ruleNames(text)
        val next = (listOf(render(program.query)) + rules.filter { it.name in names }.map { it.render() }).joinToString("\n")
        if (next == text) return text
        text = next
    }
}
