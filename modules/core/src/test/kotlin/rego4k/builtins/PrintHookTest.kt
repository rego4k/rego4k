package rego4k.builtins

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.values.Obj
import rego4k.values.Str

class PrintHookTest {
    private val policy = Rego().compile(
        mapOf(
            RegoFileName("p.rego") to RegoFile(
                """
                package p
                xs := [1, 2]
                printed if {
                    print("user", input.user, input.missing, {"a": [1, 2]}, {3, 1}, set(), null, 1.5)
                    print(xs, xs[0])
                }
                """.trimIndent(),
            ),
        ),
    )

    @Test
    fun `the hook gets the messages of print, as OPA prints them`() {
        val messages = ArrayList<String>()
        val solutions = policy.prepare("data.p.printed").result(input = Obj.of("user" to Str("alice")), printHook = messages::add).solutions
        assertEquals(1, solutions.size)
        assertEquals(
            listOf(
                "user alice <undefined> {\"a\": [1, 2]} {1, 3} set() null 1.5",
                "[1, 2] 1",
            ),
            messages,
        )
    }

    @Test
    fun `without a hook, print gives true and prints nothing`() {
        assertEquals(1, policy.prepare("data.p.printed").result().solutions.size)
    }
}
