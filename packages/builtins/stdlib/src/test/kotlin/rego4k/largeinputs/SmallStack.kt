package rego4k.largeinputs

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
