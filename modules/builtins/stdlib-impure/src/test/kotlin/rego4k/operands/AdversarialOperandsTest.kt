package rego4k.operands

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Value
import rego4k.yaml.yaml
import java.io.File
import kotlin.random.Random

/**
 * A builtin must give a value, be undefined, or fail with a builtin error. No Java exception may escape it: an escaped
 * exception stops the query with `eval_internal_error`, but OPA gives a result or an error of the builtin.
 *
 * The test calls each builtin with the operands of `operands.txt`, of each type, also of the wrong type. The operands
 * come from `input`, so the type checker does not reject them. For each argument, each operand occurs one time. Then
 * 300 calls have random operands.
 */
class AdversarialOperandsTest {
    private val builtins = Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml
    private val policy = Rego(builtins).compile(emptyMap())

    /**
     * The builtins that use the network or wait, and the builtins whose operands give the size of the result. As in OPA,
     * `numbers.range(0, 1e18)` and `net.cidr_expand("10.0.0.0/8")` use all the memory. OPA has no limit for them.
     */
    private val excluded = setOf("http.send", "net.lookup_ip_addr", "test.sleep", "numbers.range", "numbers.range_step", "net.cidr_expand")

    private val operands: List<Value> = File("src/test/kotlin/rego4k/operands/operands.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { policy.eval(it) ?: error("the operand $it has no value") }

    /** The argument lists of a builtin with [arity] arguments. */
    private fun calls(arity: Int, random: Random): List<List<Value>> =
        (0 until arity).flatMap { i -> operands.map { v -> List(arity) { j -> if (j == i) v else operands[(i + j) % operands.size] } } } +
            List(300) { List(arity) { operands[random.nextInt(operands.size)] } }

    @Test
    fun `no exception escapes a builtin`() {
        val random = Random(1)
        val failures = sortedMapOf<String, String>()
        for ((name, type) in builtins.types.toSortedMap()) {
            if (name in excluded || !name.first().isLetter()) continue
            val arity = type.args.size
            val prepared = policy.prepare("x := $name(${(0 until arity).joinToString(", ") { "input[$it]" }})")
            for (args in calls(arity, random)) {
                try {
                    prepared.eval(Arr(args), strictBuiltinErrors = true)
                } catch (e: RegoException) {
                    if (e.code == RegoException.INTERNAL) failures.putIfAbsent(name, "${e.message} with $args")
                }
            }
        }
        assertEquals("", failures.entries.joinToString("\n") { "${it.key}: ${it.value}" })
    }
}
