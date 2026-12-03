package rego4k.ast.traversals

import rego4k.optins.Rego4kVolatile

// The checks and the evaluator get the vars of a body and of the bodies around it as a test of a name: a function
// `(String) -> Boolean`. Thus a nested body can add its vars without a copy of the vars around it. Each nested body,
// for example a comprehension, adds a link to a chain of tests. A loop examines the chain, not a recursion. Thus
// closures nested 10000 levels deep do not overflow the stack.

/** The test that is true for a name if [inner] is true for it, or if this test is true for it. */
@Rego4kVolatile fun ((String) -> Boolean).or(inner: (String) -> Boolean): (String) -> Boolean = Link(this, inner)

/**
 * A link of a chain of tests: the test of a nested body ([inner]) and the test of the bodies around it ([outer]). The
 * link first examines the [root] of the chain, for example the globals or `input`. Thus the test of such a name does not
 * walk the chain, and a nesting of 10000 levels that reads `input` at each level takes linear time.
 */
private class Link(val outer: (String) -> Boolean, val inner: (String) -> Boolean) : (String) -> Boolean {
    /** The test at the end of the chain: the test of the outermost body. */
    private val root: (String) -> Boolean = if (outer is Link) outer.root else outer

    override fun invoke(name: String): Boolean {
        if (root(name)) return true
        var test: (String) -> Boolean = this
        while (test is Link) {
            if (test.inner(name)) return true
            test = test.outer
        }
        return false
    }
}
