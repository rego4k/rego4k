package rego4k.builtins

import rego4k.*
import java.math.BigDecimal
import java.math.BigInteger
import java.security.MessageDigest
import java.util.regex.Pattern
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object Glob {
    /** Translates a gobwas/glob pattern into a regex. */
    fun toRegex(glob: String, delimiters: List<String>): String {
        val notDelim = if (delimiters.isEmpty()) "." else "[^" + delimiters.joinToString("") { d ->
            d.map { c -> if (c in "\\[]^-&") "\\$c" else c.toString() }.joinToString("")
        } + "]"
        val sb = StringBuilder("^")
        var i = 0
        var inAlt = 0
        while (i < glob.length) {
            val c = glob[i]
            when {
                c == '\\' -> {
                    i++
                    if (i >= glob.length) throw err("unexpected end of input")
                    sb.append(Pattern.quote(glob[i].toString()))
                }
                c == '*' -> if (i + 1 < glob.length && glob[i + 1] == '*') { sb.append(".*"); i++ } else sb.append("$notDelim*")
                c == '?' -> sb.append(notDelim)
                c == '[' -> {
                    val end = glob.indexOf(']', i + 1)
                    if (end < 0) throw err("unexpected end of input")
                    var body = glob.substring(i + 1, end)
                    val neg = body.startsWith("!")
                    if (neg) body = body.substring(1)
                    sb.append('[').append(if (neg) "^" else "").append(body.replace("\\", "\\\\").replace("[", "\\[")).append(']')
                    i = end
                }
                c == '{' -> { inAlt++; sb.append("(?:") }
                c == '}' && inAlt > 0 -> { inAlt--; sb.append(")") }
                c == ',' && inAlt > 0 -> sb.append("|")
                else -> sb.append(Pattern.quote(c.toString()))
            }
            i++
        }
        if (inAlt > 0) throw err("unexpected end of input")
        return sb.append("$").toString()
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<Pair<String, List<String>>, Pattern>()

    val all = listOf(
        b("glob.match", 3) { args ->
            val pattern = args.str(0)
            val delims: List<String> = when (val d = args[1]) {
                is Null -> emptyList()
                is Arr -> d.items.map { (it as? Str)?.value ?: throw OperandTypeException("operand 2 must be array of strings but got array containing ${it.typeName}") }
                    .ifEmpty { listOf(".") }
                else -> throw typeError(2, d, "array", "null")
            }
            val p = cache.getOrPut(pattern to delims) { Pattern.compile(toRegex(pattern, delims), Pattern.DOTALL) }
            Bool(p.matcher(args.str(2)).matches())
        },
        b("glob.quote_meta", 1) { args ->
            val s = args.str(0)
            val sb = StringBuilder()
            for (c in s) { if (c in "*?\\[]{}") sb.append('\\'); sb.append(c) }
            Str(sb.toString())
        },
    )
}

internal object Misc {
    private fun bitsOp(name: String, f: (BigInteger, BigInteger) -> BigInteger) = b(name, 2) { args ->
        val x = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
        val y = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
        Num(f(x, y))
    }

    private fun hash(alg: String, s: String) = MessageDigest.getInstance(alg).digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun hmac(alg: String, msg: String, key: String): String {
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(key.toByteArray().let { if (it.isEmpty()) ByteArray(1).copyOf(0) else it }, alg).let { it })
        return mac.doFinal(msg.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun safeHmac(alg: String, msg: String, key: String): String = try {
        hmac(alg, msg, key)
    } catch (e: IllegalArgumentException) {
        // empty keys are rejected by SecretKeySpec; HMAC with an empty key equals HMAC with a zero block
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(ByteArray(1), alg))
        val blockKey = object : javax.crypto.SecretKey {
            override fun getAlgorithm() = alg
            override fun getFormat() = "RAW"
            override fun getEncoded() = ByteArray(0)
        }
        mac.init(blockKey)
        mac.doFinal(msg.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------ units

    private val unitMultipliers: Map<String, BigDecimal> = run {
        val m = HashMap<String, BigDecimal>()
        m[""] = BigDecimal.ONE
        m["m"] = BigDecimal("0.001")
        val dec = listOf("k" to 1, "M" to 2, "G" to 3, "T" to 4, "P" to 5, "E" to 6)
        for ((p, e) in dec) {
            m[p] = BigDecimal.TEN.pow(3 * e)
            m[p + "i"] = BigDecimal(2).pow(10 * e)
        }
        m["K"] = BigDecimal(1000)
        m["Ki"] = BigDecimal(1024)
        m
    }

    private fun parseUnits(s0: String, bytes: Boolean): BigDecimal {
        val what = if (bytes) "byte amount" else "amount"
        val s = s0.replace("\"", "")
        if (s.contains(' ')) throw err("spaces not allowed in resource strings")
        var i = 0
        if (i < s.length && (s[i] == '-' || s[i] == '+')) i++
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
        // an exponent only if followed by digits: "10e" is 10 exa
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            var j = i + 1
            if (j < s.length && (s[j] == '-' || s[j] == '+')) j++
            if (j < s.length && s[j].isDigit()) { while (j < s.length && s[j].isDigit()) j++; i = j }
        }
        val numPart = s.substring(0, i)
        val unit = s.substring(i)
        if (numPart.isEmpty() || numPart == "-" || numPart == "+") throw err("no $what provided")
        val n = try { BigDecimal(numPart) } catch (e: NumberFormatException) { throw err("could not parse $what to a number") }
            catch (e: ArithmeticException) { throw err("exponent too large") }
        if (Math.abs(n.precision().toLong() - n.scale() - 1) > 32768) throw err("exponent too large")
        val u = unit.lowercase()
        val mult: BigDecimal = if (bytes) {
            when (u.removeSuffix("b").let { if (u == "b") "" else it }) {
                "" -> BigDecimal.ONE
                "k" -> BigDecimal(1000); "ki" -> BigDecimal(1024)
                "m" -> BigDecimal.TEN.pow(6); "mi" -> BigDecimal(2).pow(20)
                "g" -> BigDecimal.TEN.pow(9); "gi" -> BigDecimal(2).pow(30)
                "t" -> BigDecimal.TEN.pow(12); "ti" -> BigDecimal(2).pow(40)
                "p" -> BigDecimal.TEN.pow(15); "pi" -> BigDecimal(2).pow(50)
                "e" -> BigDecimal.TEN.pow(18); "ei" -> BigDecimal(2).pow(60)
                else -> throw err("byte unit $unit not recognized")
            }
        } else if (unit == "m") BigDecimal("0.001")
        else when (u) {
            "" -> BigDecimal.ONE
            "k" -> BigDecimal(1000); "ki" -> BigDecimal(1024)
            "m" -> BigDecimal.TEN.pow(6); "mi" -> BigDecimal(2).pow(20)
            "g" -> BigDecimal.TEN.pow(9); "gi" -> BigDecimal(2).pow(30)
            "t" -> BigDecimal.TEN.pow(12); "ti" -> BigDecimal(2).pow(40)
            "p" -> BigDecimal.TEN.pow(15); "pi" -> BigDecimal(2).pow(50)
            "e" -> BigDecimal.TEN.pow(18); "ei" -> BigDecimal(2).pow(60)
            else -> throw err("unit $unit not recognized")
        }
        val r = n.multiply(mult)
        return if (bytes) r.setScale(0, java.math.RoundingMode.FLOOR) else r
    }

    // ------------------------------------------------------------ semver

    private val semverRe = Regex(
        "^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-((?:0|[1-9]\\d*|\\d*[a-zA-Z-][0-9a-zA-Z-]*)(?:\\.(?:0|[1-9]\\d*|\\d*[a-zA-Z-][0-9a-zA-Z-]*))*))?(?:\\+([0-9a-zA-Z-]+(?:\\.[0-9a-zA-Z-]+)*))?$"
    )

    private fun semverCompare(a: String, b: String): Int {
        val ma = semverRe.find(a)!!.groupValues
        val mb = semverRe.find(b)!!.groupValues
        for (i in 1..3) {
            val c = BigInteger(ma[i]).compareTo(BigInteger(mb[i]))
            if (c != 0) return c.coerceIn(-1, 1)
        }
        val pa = ma[4]; val pb = mb[4]
        if (pa.isEmpty() && pb.isEmpty()) return 0
        if (pa.isEmpty()) return 1
        if (pb.isEmpty()) return -1
        val xa = pa.split('.'); val xb = pb.split('.')
        for (i in 0 until minOf(xa.size, xb.size)) {
            val na = xa[i].toBigIntegerOrNull(); val nb = xb[i].toBigIntegerOrNull()
            val c = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> xa[i].compareTo(xb[i])
            }
            if (c != 0) return c.coerceIn(-1, 1)
        }
        return xa.size.compareTo(xb.size).coerceIn(-1, 1)
    }

    val all = listOf(
        bitsOp("bits.and", BigInteger::and),
        bitsOp("bits.or", BigInteger::or),
        bitsOp("bits.xor", BigInteger::xor),
        bitsOp("bits.lsh") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftLeft(y.toInt()) },
        bitsOp("bits.rsh") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftRight(y.toInt()) },
        b("bits.negate", 1) { args ->
            Num(args.num(0).toBigIntegerOrNull()?.not() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number"))
        },
        b("crypto.md5", 1) { args -> Str(hash("MD5", args.str(0))) },
        b("crypto.sha1", 1) { args -> Str(hash("SHA-1", args.str(0))) },
        b("crypto.sha256", 1) { args -> Str(hash("SHA-256", args.str(0))) },
        b("crypto.hmac.md5", 2) { args -> Str(safeHmac("HmacMD5", args.str(0), args.str(1))) },
        b("crypto.hmac.sha1", 2) { args -> Str(safeHmac("HmacSHA1", args.str(0), args.str(1))) },
        b("crypto.hmac.sha256", 2) { args -> Str(safeHmac("HmacSHA256", args.str(0), args.str(1))) },
        b("crypto.hmac.sha512", 2) { args -> Str(safeHmac("HmacSHA512", args.str(0), args.str(1))) },
        b("crypto.hmac.equal", 2) { args -> Bool(MessageDigest.isEqual(args.str(0).toByteArray(), args.str(1).toByteArray())) },
        b("units.parse", 1) { args -> Num(parseUnits(args.str(0), false)) },
        b("units.parse_bytes", 1) { args -> Num(parseUnits(args.str(0), true)) },
        b("semver.is_valid", 1) { args -> Bool((args[0] as? Str)?.value?.let { semverRe.matches(it) } ?: false) },
        b("semver.compare", 2) { args ->
            val a = args.str(0); val c = args.str(1)
            if (!semverRe.matches(a)) throw err("operand 1: string ${Rego.quote(a)} is not a valid SemVer")
            if (!semverRe.matches(c)) throw err("operand 2: string ${Rego.quote(c)} is not a valid SemVer")
            Num(semverCompare(a, c))
        },
        b("time.now_ns", 0) { Num(nowNanos) },
        b("opa.runtime", 0) { Obj.EMPTY },
        b("trace", 1) { args -> args.str(0); Bool.TRUE },
    )
}
