package rego4k.benchmark.engines

import rego4k.benchmark.*
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.Engine
import org.graalvm.polyglot.Source
import org.graalvm.polyglot.Value as PValue
import org.graalvm.polyglot.io.ByteSequence
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.graalvm.polyglot.proxy.ProxyObject
import java.io.File
import java.nio.ByteOrder

/**
 * Runs a wasm policy on GraalWasm. OPA compiled the policy. The class uses the OPA wasm ABI (the `opa_eval` fast path of v1.2 and later).
 *
 * The class parses the data into the wasm heap one time. Each evaluation has these steps:
 * 1. It writes the input JSON after the data.
 * 2. It calls `opa_eval`.
 * 3. It reads back the result JSON.
 *
 * Each call resets the heap to the position immediately after the data.
 */
class OpaWasm private constructor(private val context: Context, private val exports: PValue, private val memory: PValue, private val entrypoint: Int, dataJson: String) : AutoCloseable {
    /** Diagnostics: these functions do only the ABI call, or only the input write. */
    fun evalOnly(len: Int) = call("opa_eval", 0, entrypoint, dataAddr, heapBase, len, heapBase + len, 0)
    fun writeInputOnly(b: ByteArray?) { if (b != null) write(heapBase, b) }

    private val fns = HashMap<String, PValue>()
    private val chunk = ByteArray(4096)
    private val dataAddr: Int
    private val heapBase: Int

    init {
        val bytes = dataJson.toByteArray()
        val p = call("opa_malloc", bytes.size)
        write(p, bytes)
        dataAddr = call("opa_json_parse", p, bytes.size)
        if (dataAddr == 0) throw IllegalStateException("opa_json_parse failed for data")
        heapBase = call("opa_heap_ptr_get")
    }

    /** Evaluates the entrypoint against [inputJson]. If [inputJson] is null, there is no input. Returns the result-set JSON of OPA. */
    fun eval(inputJson: ByteArray?): String {
        val len = inputJson?.size ?: 0
        if (inputJson != null) write(heapBase, inputJson)
        val result = call("opa_eval", 0, entrypoint, dataAddr, heapBase, len, heapBase + len, 0)
        return readCString(result)
    }

    private fun call(name: String, vararg a: Int): Int = fns.getOrPut(name) { exports.getMember(name) ?: error("missing export $name") }.execute(*a.toTypedArray()).asInt()

    private fun write(addr: Int, b: ByteArray) {
        var i = 0
        while (i + 8 <= b.size) {
            var v = 0L
            for (j in 7 downTo 0) v = (v shl 8) or (b[i + j].toLong() and 0xff)
            memory.writeBufferLong(ByteOrder.LITTLE_ENDIAN, (addr + i).toLong(), v); i += 8
        }
        while (i < b.size) { memory.writeBufferByte((addr + i).toLong(), b[i]); i++ }
    }

    private fun readCString(addr: Int): String {
        val out = java.io.ByteArrayOutputStream()
        var off = addr.toLong()
        val size = memory.bufferSize
        while (true) {
            val n = minOf(chunk.size.toLong(), size - off).toInt()
            memory.readBuffer(off, chunk, 0, n)
            val z = (0 until n).firstOrNull { chunk[it] == 0.toByte() }
            if (z != null) { out.write(chunk, 0, z); return out.toString(Charsets.UTF_8) }
            out.write(chunk, 0, n); off += n
            if (n == 0) error("unterminated string")
        }
    }

    override fun close() = context.close()

    class UnsupportedPolicy(msg: String) : Exception(msg)

    companion object {
        /** A minimal module that exports a memory that can grow (2 pages). The policy gets it as `env.memory`. */
        private val memoryModule = byteArrayOf(
            0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00,
            0x05, 0x03, 0x01, 0x00, 0x02,
            0x07, 0x0a, 0x01, 0x06, 0x6d, 0x65, 0x6d, 0x6f, 0x72, 0x79, 0x02, 0x00,
        )
        /** Extra polyglot engine options, from -Dbench.engineOptions=key=value,key=value (for example, Truffle compilation thresholds). */
        val engineOptions: Map<String, String> = System.getProperty("bench.engineOptions").orEmpty().split(',').filter { it.isNotBlank() }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        val engine: Engine by lazy {
            Engine.newBuilder("wasm").option("engine.WarnInterpreterOnly", "false").allowExperimentalOptions(true).options(engineOptions).build()
        }
        private val memorySource: Source = Source.newBuilder("wasm", ByteSequence.create(memoryModule), "memory").cached(true).buildLiteral()
        private val sources = HashMap<File, Source>()

        fun source(wasm: File): Source = synchronized(sources) {
            sources.getOrPut(wasm) { Source.newBuilder("wasm", ByteSequence.create(wasm.readBytes()), wasm.parentFile.name).cached(true).build() }
        }

        fun load(wasm: File, dataJson: String): OpaWasm {
            val ctx = Context.newBuilder("wasm").engine(engine).build()
            try {
                val memory = ctx.eval(memorySource).newInstance().getMember("exports").getMember("memory")
                fun fn(f: (Array<out PValue>) -> Any?) = ProxyExecutable { a -> f(a) }
                val abort = fn { a -> throw IllegalStateException("opa_abort: ${readString(memory, a[0].asInt())}") }
                val builtin = fn { a -> throw UnsupportedPolicy("host builtin ${a[0].asInt()} called") }
                val env = mapOf<String, Any>(
                    "memory" to memory,
                    "opa_abort" to abort,
                    "opa_println" to fn { null },
                    "opa_builtin0" to builtin, "opa_builtin1" to builtin, "opa_builtin2" to builtin,
                    "opa_builtin3" to builtin, "opa_builtin4" to builtin,
                )
                val instance = ctx.eval(source(wasm)).newInstance(ProxyObject.fromMap(mapOf("env" to ProxyObject.fromMap(env))))
                val exports = instance.getMember("exports")
                if (exports.getMember("opa_eval") == null) throw UnsupportedPolicy("wasm ABI without opa_eval")
                fun dump(addr: Int) = readString(memory, exports.getMember("opa_json_dump").execute(addr).asInt())
                val builtins = dump(exports.getMember("builtins").execute().asInt())
                if (builtins != "{}") throw UnsupportedPolicy("needs host builtins $builtins")
                val eps = parseJson(dump(exports.getMember("entrypoints").execute().asInt())) as rego4k.values.Obj
                val ep = (eps[rego4k.values.Str(ENTRYPOINT)] as? rego4k.values.Num)?.value?.toInt() ?: throw UnsupportedPolicy("no entrypoint $ENTRYPOINT")
                return OpaWasm(ctx, exports, memory, ep, dataJson)
            } catch (e: Throwable) {
                ctx.close(true); throw e
            }
        }

        private fun readString(memory: PValue, addr: Int): String {
            val b = java.io.ByteArrayOutputStream()
            var i = addr.toLong()
            while (true) { val c = memory.readBufferByte(i++); if (c == 0.toByte()) break; b.write(c.toInt()) }
            return b.toString(Charsets.UTF_8)
        }
    }
}
