package rego4k.builtins.contexts

/**
 * Gets the output of each call of `print` in one query (see `Prepared.result`), as OPA's `print.Hook` does.
 *
 * The evaluator makes one message for each combination of the values of the args, with a space between the args. A
 * string arg gives its text without quotes. Another value gives its Rego text. An undefined arg gives `<undefined>`.
 *
 * ```rego
 * print("user", input.user, input.missing)     # user alice <undefined>, if input.user is "alice"
 * print({"a": [1, 2]}, {1})                    # {"a": [1, 2]} {1}
 * print(x)                                     # two messages, 1 and 2, if x has the values 1 and 2
 * ```
 *
 * [NONE] keeps nothing. Then the evaluator does not make the messages, but it still evaluates each arg, because an arg
 * can give an error.
 *
 * ```
 * val output = StringBuilder()
 * query.result(printHook = { message -> output.appendLine(message) })
 * ```
 */
fun interface PrintHook {
    fun print(message: String)

    companion object {
        /** Keeps nothing. */
        @JvmField
        val NONE = PrintHook { }
    }
}
