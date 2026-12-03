package rego4k.signing.verifier.bundles

/**
 * The name of a bundle in a server that hosts more than one bundle, for example `billing`. A signed decision can name
 * its bundle, so that a verifier knows which policy decided. The name has 1 to 64 characters: ASCII letters, digits,
 * `.`, `_` and `-`, with a letter or a digit first. Thus it is one segment of a URI path. If the name is not valid, the
 * constructor throws an [IllegalArgumentException].
 */
@JvmInline
value class BundleName(val value: String) {
    init {
        require(NAME.matches(value)) { "the bundle name '$value' is not 1 to 64 ASCII letters, digits, '.', '_' and '-', with a letter or a digit first" }
    }

    override fun toString() = value

    private companion object {
        val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
    }
}
