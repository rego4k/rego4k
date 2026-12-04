package rego4k.debugger.catalogs

import rego4k.debugger.signals.SourceFile

/**
 * A catalog in memory with the bundle `billing`, which it can write, with the example entrypoint `billing/allow`, and
 * the read-only bundle `empty`. A save changes the files of `billing` in [saved], and a test can change them as
 * another editor does.
 */
class MemoryCatalog : WritableCatalog {
    val saved = BILLING.toMutableList()

    override fun bundles() = listOf(CatalogBundle("billing", "7", "6c1f4a2b9d0e11aa", listOf("billing/allow")), CatalogBundle("empty", null, "00"))

    override fun files(name: String) = when (name) {
        "billing" -> saved.toList()
        "empty" -> emptyList()
        else -> null
    }

    override fun readOnly(name: String) = if (name == "empty") "The bundle empty is read-only." else null

    override fun save(name: String, changes: List<FileChange>): String {
        for (change in changes) {
            val now = saved.firstOrNull { it.name == change.name }
            if (now?.hash != change.read) throw SaveException("${change.name} changed since the page read it.")
        }
        for (change in changes) {
            saved.removeIf { it.name == change.name }
            if (change is FileChange.Write) saved += change.file
        }
        val (written, deleted) = changes.partition { it is FileChange.Write }
        return listOfNotNull(
            "Saved ${written.joinToString(" and ") { it.name }}.".takeIf { written.isNotEmpty() },
            "Deleted ${deleted.joinToString(" and ") { it.name }}.".takeIf { deleted.isNotEmpty() },
        ).joinToString(" ")
    }

    companion object {
        /** The files of the bundle `billing`: two modules, a data file and an example input. */
        val BILLING = listOf(
            SourceFile("billing/policy.rego", "package billing\n\nallow if input.amount < data.billing.limit\n"),
            SourceFile(
                "billing/policy_test.rego",
                "package billing\n\ntest_small if allow with input as {\"amount\": 5}\n\ntest_large if not allow with input as {\"amount\": 500}\n",
            ),
            SourceFile("billing/data.json", """{"limit": 100}"""),
            SourceFile("billing/examples/huge.input.json", """{"amount": 1000000}"""),
        )
    }
}
