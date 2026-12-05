package rego4k.fuzz.bundles

import rego4k.bundles.Bundle
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.errors.BundleException
import rego4k.errors.RegoException
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.PropertyBreak
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlin.random.Random

/**
 * `BundleArchive.read` and `Bundle.read` read a `.tar.gz` bundle without a crash and with bounded memory, and they
 * reject a bundle that is not valid with a [BundleException] or an `IOException`, never with another exception. The
 * target makes hostile archives: a header that claims a huge size, a path with `..`, an absolute start or odd
 * characters, duplicate paths, many entries, deep nesting, a truncated archive, a long name of the pax or GNU format,
 * and a signed or a delta bundle. A header can claim any size, so the reader must not reserve memory for the claim
 * (OPA issue #9682). For a clean bundle, the target also compares the result with `opa build`.
 */
class BundleArchives(private val opa: File) : Target<BundleCase> {
    override val name = "bundles/reading"
    override val code = listOf("rego4k.bundles.archives", "rego4k.bundles", "rego4k.bundles.files")
    override val gateCount = 150

    override fun cases(seed: Long, index: Int): List<BundleCase> {
        val rng = Random(seed * 1_000_003 + index)
        val (bytes, kind, clean) = Archives.generate(rng)
        return listOf(BundleCase("bun$seed-$index/$kind", bytes, clean))
    }

    override fun examiner() = object : Examiner<BundleCase> {
        override fun examine(case: BundleCase): Verdict {
            // The reader must read the archive without a crash. A BundleException or an IOException is a clean rejection.
            val files = try {
                BundleArchive.read(ByteArrayInputStream(case.bytes))
            } catch (_: BundleException) {
                null
            } catch (_: IOException) {
                null
            } catch (e: Throwable) {
                return crash("BundleArchive.read", case, e)
            }
            if (files != null) {
                try {
                    Bundle.of(files)
                } catch (_: BundleException) {
                } catch (e: Throwable) {
                    return crash("Bundle.of", case, e)
                }
            }
            if (case.clean) return compareWithOpa(case)
            return Verdict.Holds
        }

        /** The clean bundle must have the same acceptance in rego4k and in `opa build`. */
        private fun compareWithOpa(case: BundleCase): Verdict {
            if (!opa.canExecute()) return Verdict.Skipped("no opa binary to compare a clean bundle")
            val rego4k = readsInRego4k(case.bytes)
            val opa = buildsInOpa(case.bytes)
            return if (rego4k == opa) Verdict.Holds
            else PropertyBreak("OPA_MISMATCH", "OPA_MISMATCH", "rego4k accepts $rego4k, opa accepts $opa", "rego4k accepts $rego4k, but opa accepts $opa\n\n${case.text}")
        }

        private fun readsInRego4k(bytes: ByteArray): Boolean = try {
            val bundle = Bundle.read(ByteArrayInputStream(bytes))
            bundle.compile(REGO)
            bundle.data(REGO)
            true
        } catch (_: BundleException) {
            false
        } catch (_: RegoException) {
            false
        }

        private fun buildsInOpa(bytes: ByteArray): Boolean {
            val input = File.createTempFile("bundle", ".tar.gz")
            val output = File.createTempFile("built", ".tar.gz")
            return try {
                input.writeBytes(bytes)
                val process = ProcessBuilder(opa.path, "build", "-b", input.path, "-o", output.path).redirectErrorStream(true).start()
                process.inputStream.readBytes()
                process.waitFor() == 0
            } finally {
                input.delete()
                output.delete()
            }
        }

        private fun crash(step: String, case: BundleCase, e: Throwable) =
            PropertyBreak("CRASH", "CRASH | $step | ${e.javaClass.simpleName}", "$step threw $e", "$step threw $e, not a BundleException\n\n${case.text}")
    }
}

/** A case of the bundle-reading target: the [bytes] of a `.tar.gz` archive, and whether it is a [clean] bundle. */
class BundleCase(override val name: String, val bytes: ByteArray, val clean: Boolean) : Case {
    override val size get() = bytes.size
    override val text get() = "name: $name\nclean: $clean\n# the archive as base64 of the .tar.gz bytes:\narchive: ${Base64.getEncoder().encodeToString(bytes)}\n"
}
