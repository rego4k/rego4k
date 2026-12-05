package rego4k.sources.reads

/** Gets each read of a lazy document (see `LazyDocument`). It gets each aspect of a path one time. */
fun interface ReadRecorder {
    fun record(read: Read)

    companion object {
        /** Keeps no reads. */
        val NONE = ReadRecorder { }
    }
}
