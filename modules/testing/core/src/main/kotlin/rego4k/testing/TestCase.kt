package rego4k.testing

import rego4k.evaluator.tracers.TraceEvent
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Value
import java.util.TreeMap

/**
 * A test case of a test rule with a ref head (OPA's `tester.SubResult`). Each var of the ref after the name of the test
 * gives a level of test cases.
 *
 * ```rego
 * test_sums[tc.note] if {
 *     some tc in [{"note": "one", "a": 1, "sum": 2}, {"note": "two", "a": 1, "sum": 3}]
 *     tc.a + 1 == tc.sum
 * }
 * # TestCase("one", passed = true), TestCase("two", passed = false)
 * ```
 */
data class TestCase(val name: String, val passed: Boolean, val cases: List<TestCase>) {
    companion object {
        /**
         * The test cases of a test rule, as OPA finds them (`tester.subResults`):
         * 1. Each key of the [value] of the rule is a test case. It passes if its value is `true`. If its value is an
         *    object, its keys are the test cases of the next level. A `null` value gives a test case with no name that passes.
         * 2. Each [TraceEvent.TestCase] gives the path of a test case that the rule reached. If the value does not have the
         *    test case, the test case fails, because the body failed after the call of `internal.test_case`.
         *
         * A key or a part of a path is its string, or else its JSON text. Gives the test cases in the order of their
         * names, and true if each passed.
         */
        fun of(value: Value, events: List<TraceEvent.TestCase>): Pair<List<TestCase>, Boolean> {
            val tree = Tree()
            (value as? Obj)?.entries?.forEach { (key, v) -> tree.nodes[name(key)] = node(name(key), v) }
            var passed = tree.nodes.values.all { it.passed }
            for (event in events) {
                val path = (event.path as? Arr)?.items ?: continue
                if (tree.reached(path.map(::name))) passed = false
            }
            return tree.cases() to passed
        }

        private fun name(key: Value) = JsonWriter.jsonKey(key).value

        private fun node(name: String, value: Value): Node = when (value) {
            Null -> Node("", true)
            is Obj -> Node(name, true).apply {
                value.entries.forEach { (key, v) -> children.nodes[name(key)] = node(name(key), v) }
                passed = children.nodes.values.all { it.passed }
            }
            is Bool -> Node(name, value.value)
            else -> Node(name, false)
        }
    }

    /** A test case while [of] finds the test cases. */
    private class Node(val name: String, var passed: Boolean) {
        val children = Tree()
    }

    /** The test cases of one level, by name. */
    private class Tree {
        val nodes = TreeMap<String, Node>()

        /**
         * Marks the test case at [path] as reached (OPA's `SubResultMap.update`). A new test case fails. Returns true if
         * the test case fails. A failed test case fails each test case above it.
         */
        fun reached(path: List<String>): Boolean {
            if (path.isEmpty()) return true
            val node = nodes.getOrPut(path[0]) { Node(path[0], false) }
            if (path.size == 1) return !node.passed
            val failed = node.children.reached(path.drop(1))
            if (failed) node.passed = false
            return failed
        }

        fun cases(): List<TestCase> = nodes.values.map { TestCase(it.name, it.passed, it.children.cases()) }
    }
}
