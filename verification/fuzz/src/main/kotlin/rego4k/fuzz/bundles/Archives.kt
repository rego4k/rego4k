package rego4k.fuzz.bundles

import rego4k.fuzz.bundles.HostileTars.Entry
import kotlin.random.Random

/** Makes the `.tar.gz` bytes of one case: a clean bundle, or a hostile archive of one of the kinds. */
object Archives {
    /** The bytes, a label for the kind, and whether it is a clean bundle (for the comparison with opa). */
    fun generate(rng: Random): Triple<ByteArray, String, Boolean> {
        if (rng.nextInt(4) == 0) return clean(rng)
        return when (rng.nextInt(18)) {
            0 -> hostile("huge-size", listOf(Entry("policy.rego", bytes("package p\n"), declaredSize = "77777777777")))
            1 -> hostile("bad-octal-size", listOf(Entry("data.json", bytes("{}"), declaredSize = "9999abc9999")))
            2 -> hostile("dotdot-path", listOf(Entry("a/../../etc/evil.rego", bytes("package evil\n"))))
            3 -> hostile("absolute-path", listOf(Entry("/etc/passwd.json", bytes("{}")), Entry("/policy.rego", bytes("package p\n"))))
            4 -> hostile("odd-chars", listOf(Entry("we ird\t/ƒø.rego", bytes("package p\n")), Entry("sp ace/data.json", bytes("{}"))))
            5 -> hostile("duplicate-data", listOf(Entry("x/data.json", bytes("""{"a":1}""")), Entry("x/data.json", bytes("""{"b":2}"""))))
            6 -> hostile("duplicate-module", listOf(Entry("p.rego", bytes("package p\n")), Entry("p.rego", bytes("package q\n"))))
            7 -> hostile("many-entries", (0 until 100 + rng.nextInt(200)).map { Entry("m$it/data.json", bytes("{}")) })
            8 -> hostile("deep-nesting", listOf(Entry((0 until 50 + rng.nextInt(150)).joinToString("/") { "a" } + "/data.json", bytes("{}"))))
            9 -> rawTar("truncate-mid", listOf(Entry("policy.rego", bytes("package p\n".repeat(60)))), truncateAt = 520)
            10 -> rawTar("no-end-blocks", listOf(Entry("data.json", bytes("{}"))), endBlocks = false)
            11 -> hostile("pax-longname", listOf(paxLongName("x".repeat(200) + ".rego"), Entry("short.rego", bytes("package p\n"))))
            12 -> hostile("gnu-longname", listOf(Entry("longpath", ("y".repeat(200) + "/data.json\u0000").toByteArray(), typeFlag = 'L'), Entry("short/data.json", bytes("{}"))))
            13 -> hostile("signed-bundle", listOf(Entry(".signatures.json", bytes("""{"signatures":[]}""")), Entry("policy.rego", bytes("package p\n"))))
            14 -> hostile("delta-bundle", listOf(Entry("patch.json", bytes("[]")), Entry("data.json", bytes("{}"))))
            15 -> hostile("wasm-and-weird-typeflag", listOf(Entry("policy.wasm", bytes("\u0000asm")), Entry("adir", bytes(""), typeFlag = '5'), Entry("data.json", bytes("{}"))))
            16 -> notGzip("not-gzip", listOf(Entry("data.json", bytes("{}"))))
            else -> corruptGzip("corrupt-gzip", rng)
        }
    }

    /** A clean, valid bundle that opa and rego4k both accept. */
    private fun clean(rng: Random): Triple<ByteArray, String, Boolean> {
        val entries = buildList {
            add(Entry("policy.rego", bytes("package p\n\nallow := true\n")))
            if (rng.nextBoolean()) add(Entry("x/data.json", bytes("""{"n": 1}""")))
            when (rng.nextInt(3)) {
                0 -> {}
                1 -> add(Entry(".manifest", bytes("""{"revision": "r1"}""")))
                else -> add(Entry(".manifest", bytes("""{"roots": ["p", "x"]}""")))
            }
        }
        return Triple(HostileTars.gzip(HostileTars.tar(entries)), "clean", true)
    }

    private fun hostile(kind: String, entries: List<Entry>) = Triple(HostileTars.gzip(HostileTars.tar(entries)), kind, false)

    private fun rawTar(kind: String, entries: List<Entry>, endBlocks: Boolean = true, truncateAt: Int = -1) =
        Triple(HostileTars.gzip(HostileTars.tar(entries, endBlocks, truncateAt)), kind, false)

    private fun notGzip(kind: String, entries: List<Entry>) = Triple(HostileTars.tar(entries), kind, false)

    private fun corruptGzip(kind: String, rng: Random): Triple<ByteArray, String, Boolean> {
        val gzip = HostileTars.gzip(HostileTars.tar(listOf(Entry("data.json", bytes("{}")))))
        for (i in 0 until 5) gzip[rng.nextInt(gzip.size)] = (gzip[rng.nextInt(gzip.size)].toInt() xor (1 + rng.nextInt(255))).toByte()
        return Triple(gzip, kind, false)
    }

    /** A pax (`x`) entry that holds the long [path] of the next file. */
    private fun paxLongName(path: String): Entry {
        val record = "path=$path\n"
        val length = (record.length + record.length.toString().length).toString()
        return Entry("paxheader", bytes("$length $record"), typeFlag = 'x')
    }

    private fun bytes(text: String) = text.toByteArray()
}
