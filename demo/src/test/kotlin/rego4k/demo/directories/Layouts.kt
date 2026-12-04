package rego4k.demo.directories

import rego4k.bundles.archives.BundleArchive
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** Writes the [files] below this directory, each at its path, for example `bundles/payments/rego/policy.rego`. */
fun Path.write(vararg files: Pair<String, String>): Path {
    for ((path, text) in files) resolve(path).also { it.parent.createDirectories() }.writeText(text)
    return this
}

/** Writes the [files] as the `.tar.gz` file at the [path] below this directory, as `opa build` writes a bundle. */
fun Path.writeArchive(path: String, vararg files: Pair<String, String>) {
    val archive = resolve(path).also { it.parent.createDirectories() }
    Files.newOutputStream(archive).use { BundleArchive.write(files.map { (name, text) -> name to text.toByteArray() }, it) }
}

/** A loose bundle `payments` with a module in a subdirectory, a data file, a manifest, an example and a README. */
fun Path.payments(): Path = write(
    "bundles/payments/rego/payments/policy.rego" to "package payments\n\nallow if input.amount < data.payments.limit\n",
    "bundles/payments/rego/payments/data.json" to """{"limit": 100}""",
    "bundles/payments/rego/.manifest" to """{"roots": ["payments"], "metadata": {"entrypoints": ["payments/allow"]}}""",
    "bundles/payments/examples/small.json" to """{"amount": 5}""",
    "bundles/payments/README.md" to "# Payments\n\nThe policy allows a small\npayment.\n\nMore text.\n",
)
