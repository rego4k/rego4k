package rego4k.cli

import java.io.BufferedOutputStream
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStream
import java.io.PrintStream

/** The streams of a command: [out] for the output, [err] for the errors and the output of `print`, and [input] for `--stdin`. */
class Console(val out: PrintStream, val err: PrintStream, val input: InputStream) {
    companion object {
        /**
         * The standard streams of the process, in UTF-8, as a `main` needs them. [out] has a buffer, so [use] flushes it
         * after the [block].
         */
        fun standard() = Console(
            PrintStream(BufferedOutputStream(FileOutputStream(FileDescriptor.out)), false, Charsets.UTF_8),
            PrintStream(FileOutputStream(FileDescriptor.err), true, Charsets.UTF_8),
            System.`in`,
        )
    }

    /** The result of [block] with this console. Then it flushes [out]. */
    fun <T> use(block: (Console) -> T): T = try {
        block(this)
    } finally {
        out.flush()
    }
}
