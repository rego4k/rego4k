package rego4k.largeinputs

import org.junit.jupiter.api.Assertions.assertTrue

/**
 * Runs [f] on a thread with a stack of 512 KB, and returns its result. If [f] throws, this function throws the same
 * error. The default stack of a thread has 1 MB or more. Thus a test fails clearly if the stack that the code uses
 * grows with the size of its input.
 */
internal fun <T> onSmallStack(name: String, f: () -> T): T {
    var result: Result<T>? = null
    val thread = Thread(null, { result = runCatching(f) }, name, 512L * 1024)
    thread.start()
    thread.join()
    return result!!.getOrThrow()
}

/**
 * The maximum ratio of the time of size n to the time of size n / 10. If each step is linear, the ratio is about 10.
 * If a step is quadratic, the ratio is about 100. A slow or busy machine makes both times longer, so the ratio stays.
 */
private const val MAX_RATIO = 30

/** A run of size n that takes less time than this does not fail. Its time is mostly noise, and it has no slow step to find. */
private const val MIN_MS = 1_000L

/**
 * Runs [f] with [onSmallStack] for the size [n] / 10 two times, and then for the size [n]. Returns the result of the size
 * [n]. The first run warms the JIT compiler, and is not timed. Fails if the size [n] takes more than [MAX_RATIO] times as
 * long as the size [n] / 10, and more than [MIN_MS]. Thus a test fails if a step becomes quadratic, but not if the
 * machine is slow.
 */
internal fun <T> onSmallStackInLinearTime(name: String, n: Int, f: (size: Int) -> T): T {
    onSmallStack(name) { f(n / 10) }
    val small = timed { onSmallStack(name) { f(n / 10) } }.second
    val (result, large) = timed { onSmallStack(name) { f(n) } }
    assertTrue(large < MIN_MS || large < MAX_RATIO * small) {
        "$name took $large ms for the size $n, and $small ms for the size ${n / 10}. The maximum ratio is $MAX_RATIO. " +
            "Look for a step that is not linear in the size of the input."
    }
    return result
}

/** Runs [f], and returns its result and its time in milliseconds. */
private fun <T> timed(f: () -> T): Pair<T, Long> {
    val start = System.nanoTime()
    val result = f()
    return result to (System.nanoTime() - start) / 1_000_000
}
