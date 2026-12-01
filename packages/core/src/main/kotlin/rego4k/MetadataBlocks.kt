package rego4k

/**
 * What the parser of a [Rego] does with a `# METADATA` block. A block is a comment `# METADATA` in column 1, and the
 * YAML in the comments below it. It holds the annotations of the next rule or `package` declaration.
 *
 * ```
 * Rego(Builtins.stdlib + Builtins.yaml)                            // ANNOTATIONS: the default
 * Rego(Builtins.stdlib, MetadataBlocks.COMMENTS)                   // no YAML: the blocks stay comments
 * ```
 */
enum class MetadataBlocks {
    /**
     * The parser reads each block as annotations, as OPA does. It reads the YAML with the `yaml.unmarshal` builtin of the
     * engine (`rego4k-builtins-yaml`). If the engine does not have it, a block is a parse error.
     * A block with an error is a parse error, for example YAML that is not valid or a `scope` that does not fit its statement.
     */
    ANNOTATIONS,

    /**
     * The blocks stay comments, as with `ProcessAnnotation: false` in OPA's parser. Then the engine needs no YAML builtin.
     * A rule and a package have no annotations, so the results change for a policy that reads its annotations:
     * - `rego.metadata.rule()` gives `{}`.
     * - `rego.metadata.chain()` gives one entry, with the `path` of the rule and no `annotations`.
     * - A block with an error is not a parse error, and two blocks for the same package are not a type error.
     *
     * Use this option only if the policies do not read their annotations.
     */
    COMMENTS,
}
