package rego4k.trampolines

import rego4k.optins.Rego4kVolatile

/**
 * The number of levels that a recursion over a term runs on the JVM stack. Below them, the recursion continues in a
 * [DeepRecursiveFunction], which keeps its frames on the heap. Thus a shallow term pays nothing for the
 * [DeepRecursiveFunction], and a deep term does not overflow the stack.
 *
 * A recursion of this form has three parts:
 * - An inline function does one level. It gets the recursion for the parts of the term as a lambda.
 * - A function runs the levels on the JVM stack. It counts the depth, and at [STACK_LEVELS] it calls the third part.
 * - A [DeepRecursiveFunction] runs the levels below. Its lambda for the parts calls `callRecursive`.
 */
@Rego4kVolatile const val STACK_LEVELS = 100
