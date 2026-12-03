package rego4k.parser.grammar

import parser4k.Parser
import rego4k.optins.Rego4kVolatile

/**
 * The nesting of the parsers of one parse. A deep nesting in the source text, for example 10000 levels of brackets, is
 * also a deep nesting of the parsers. Go's stacks grow, so OPA's parser has no limit there. The stack of a JVM thread
 * has a fixed size, so the parsers continue on new threads:
 * - The first [CALLER_LEVELS] levels run on the stack of the caller. Most policies need fewer levels.
 * - Then each [THREAD_LEVELS] levels run on a new thread with a stack of [THREAD_STACK_BYTES].
 *
 * Only one thread runs at a time: a thread waits for the thread that it starts.
 */
@Rego4kVolatile class Nesting {
    /** The number of [nested] parsers that run now, each inside the one before it. */
    private var depth = 0

    /** [parser] as one level of the nesting. */
    fun <T> nested(parser: Parser<T>): Parser<T> = Parser { input ->
        depth++
        try {
            if (depth % THREAD_LEVELS == CALLER_LEVELS) onNewThread { parser.parse(input) } else parser.parse(input)
        } finally {
            depth--
        }
    }

    private companion object {
        /** A level uses less than 1 KB of the stack. Thus the levels on the stack of the caller use less than 128 KB. */
        const val CALLER_LEVELS = 128

        /** The levels of each new thread use less than 8 MB of its stack. */
        const val THREAD_LEVELS = 8192
        const val THREAD_STACK_BYTES = 32L * 1024 * 1024

        /** Runs [f] on a new thread, and waits for its result. If [f] throws, this function throws the same error. */
        fun <T> onNewThread(f: () -> T): T {
            var result: Result<T>? = null
            val thread = Thread(null, { result = runCatching(f) }, "rego4k-parser", THREAD_STACK_BYTES)
            thread.start()
            thread.join()
            return result!!.getOrThrow()
        }
    }
}
