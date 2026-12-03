package rego4k.trampolines

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import rego4k.optins.Rego4kVolatile

/**
 * Runs a suspend function so that the depth of its nested calls has no limit. When the JVM stack gets deep, the
 * frames of the calls move to the heap. The evaluator uses it, and the steps of the compiler that walk the nesting of
 * terms through more than one function, for example through the bodies of comprehensions.
 *
 * The evaluator is a set of suspend functions. For each suspend function that does more work after a call, the Kotlin
 * compiler makes a frame object on the heap (a [Continuation]). The frame object holds the local variables and the
 * position in the function. Thus the evaluation can stop at a [checkpoint], and continue later from the same place.
 *
 * A call usually runs on the JVM stack, as a normal call. After [CALLS] checkpoints, the trampoline suspends the
 * evaluation. This is a bounce:
 * 1. Each function on the JVM stack returns at once. Its frame object stays on the heap, with a link to the frame
 *    object of its caller.
 * 2. The loop in [run] resumes the frame object of the checkpoint. The evaluation continues on an empty JVM stack.
 * 3. When a resumed function returns, the coroutine library gives the result to the frame object of its caller. The
 *    library does this in a loop, not in a nested call. Thus the JVM stack stays shallow.
 *
 * Each cycle of nested calls in the evaluator does a checkpoint (see [checkpoint]). Thus between two bounces, the JVM
 * stack holds at most [CALLS] times the calls between two checkpoints.
 *
 * ```rego
 * r0 := r1
 * r1 := r2
 * # ...
 * r9999 := 1
 * # data.p.r0 reads r1, r1 reads r2, and so on. Each read is a nested call, and each rule body does a checkpoint.
 * # After 20 levels, the trampoline bounces. The 20 levels move to the heap, and the next level starts on an empty
 * # JVM stack. When r9999 gives 1, each level gets the value from the level below it through the frame objects.
 * ```
 *
 * The constructor is private, because only `Trampoline.run` can install a trampoline in the coroutine context.
 */
@Rego4kVolatile class Trampoline private constructor() : AbstractCoroutineContextElement(Trampoline) {
    /** The number of checkpoints since the last bounce. */
    private var calls = 0

    /** The frame object of the checkpoint that bounced, or null. The loop of [run] resumes it. */
    private var suspended: Continuation<Unit>? = null

    /** Counts a checkpoint. After [CALLS] checkpoints, it bounces. */
    suspend fun checkpoint() {
        if (++calls < CALLS) return
        calls = 0
        suspendCoroutineUninterceptedOrReturn { frame -> suspended = frame; COROUTINE_SUSPENDED }
    }

    /** The key of the trampoline in the [CoroutineContext] of the evaluation. The function [checkpoint] finds the trampoline with it. */
    companion object : CoroutineContext.Key<Trampoline> {
        /**
         * The number of checkpoints between two bounces. Between two checkpoints, the evaluator uses about 7 KB of the JVM
         * stack, so 20 checkpoints use about 140 KB. With 100, a chain of rules overflows a stack of 512 KB. A smaller
         * number makes more bounces: a bounce at each checkpoint made the bench about 8% slower.
         */
        private const val CALLS = 20

        /** Runs [f] on a new trampoline, and returns its result. If [f] throws, this function throws the same exception. */
        fun <T> run(f: suspend () -> T): T {
            val trampoline = Trampoline()
            var result: Result<T>? = null
            f.startCoroutine(Continuation(trampoline) { result = it })
            while (true) {
                val frame = trampoline.suspended ?: break
                trampoline.suspended = null
                frame.resume(Unit)
            }
            return result!!.getOrThrow()
        }
    }
}

/**
 * Counts a call of the evaluation on the [Trampoline] of the evaluation. After a fixed number of calls, the trampoline
 * moves the frames of the JVM stack to the heap.
 */
@Rego4kVolatile suspend fun checkpoint() = coroutineContext[Trampoline]!!.checkpoint()
