package rego4k.signing.verifier.inclusions

/**
 * An item of a decision whose value a signed decision can include, next to its SHA-256. A signed decision always has
 * the SHA-256 of each item. It includes the value of an item only if the signer gets the item (see [IncludedValues]).
 *
 * The [id] is the name of the item in the query parameter `include` of the decision server and in the command line,
 * for example `input,policy`.
 */
enum class Inclusion(val id: String) {
    /** The input of the query. */
    INPUT("input"),

    /**
     * The data that the query got: the base documents, for example the JSON and YAML data files of a bundle. The data
     * can hold secrets, so a decision server includes it only with the option `dangerouslyAllowDataInAttestations`.
     */
    DATA("data"),

    /**
     * The source of the policy: the `.rego` files and the `.manifest` of the bundle (see [PolicySource]). Some teams keep
     * their Rego confidential, so a decision server includes it only with the option `dangerouslyAllowPolicyInAttestations`.
     */
    POLICY("policy"),

    /**
     * The record of the calls of impure builtins, for example the responses of `http.send`, with only the parts that
     * the filters of the signer allow (see `CallFilter`). A decision with it can be reproduced. A server can send
     * requests with its own credentials, so a decision server includes it only with the option
     * `dangerouslyAllowCallsInAttestations`.
     */
    CALLS("calls"),
    ;

    companion object {
        /**
         * The items of [text], a list of ids with a comma between them, for example `input,policy`. An empty text gives
         * no items. If an id is not the id of an item, this function throws an [IllegalArgumentException].
         */
        fun parse(text: String): Set<Inclusion> =
            text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { id ->
                entries.firstOrNull { it.id == id }
                    ?: throw IllegalArgumentException("'$id' is not an item of a decision. The items are ${entries.joinToString(", ") { it.id }}")
            }.toSet()

        /** The ids of [items] in the order of the entries, with a comma between them, as [parse] reads them. */
        fun text(items: Set<Inclusion>): String = entries.filter { it in items }.joinToString(",") { it.id }
    }
}
