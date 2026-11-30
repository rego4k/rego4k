package rego4k.bundles.hashing

/** Tells [hash] if the `revision` of the manifest is part of the hash. */
enum class RevisionHashTreatment {
    /** A change to the revision changes the hash. */
    INCLUDED,

    /**
     * The hash ignores the revision. Use this if each build sets a new revision, for example a commit SHA,
     * and the hash must change only when the policy or the data changes.
     */
    EXCLUDED,
}
