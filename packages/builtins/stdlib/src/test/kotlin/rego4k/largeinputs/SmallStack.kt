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

/** The time in which a large input must compile and evaluate. A linear step takes less than 2 s, and a quadratic step much more. */
private const val LIMIT_MS = 5_000L

/** Runs [f] with [onSmallStack], and fails if it does not end in [LIMIT_MS]. Thus a test also fails if a step becomes quadratic. */
internal fun <T> onSmallStackInTime(name: String, f: () -> T): T {
    val start = System.nanoTime()
    val result = onSmallStack(name, f)
    val ms = (System.nanoTime() - start) / 1_000_000
    assertTrue(ms < LIMIT_MS) { "$name took $ms ms. The limit is $LIMIT_MS ms. Look for a step that is not linear in the size of the input." }
    return result
}
