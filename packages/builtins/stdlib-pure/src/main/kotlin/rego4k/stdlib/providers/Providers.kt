package rego4k.stdlib.providers

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.encodings.*
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import rego4k.values.*
import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.http.validateHttpRequestOperand

/** `providers.aws.sign_req`. It signs a request with AWS Signature Version 4, as `internal/providers/aws` in OPA does. */
internal object Providers {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hmac(key: ByteArray, data: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data.toByteArray())

    private fun stringSet(names: Collection<String>) = RegoText.format(SetV(names.map(::Str)))

    private val requiredConfig = listOf("aws_access_key", "aws_secret_access_key", "aws_service", "aws_region")

    val all = listOf(
        Builtin.Pure("providers.aws.sign_req", Type.function("request" to Type.objectOf(ScalarType.STRING, Type.ANY), "aws_config" to Type.objectOf(ScalarType.STRING, Type.ANY), "time_ns" to ScalarType.NUMBER, result = "signed_request" to Type.objectOf(Type.ANY, Type.ANY)), description = "Signs an HTTP request object for Amazon Web Services. Currently implements [AWS Signature Version 4 request signing](https://docs.aws.amazon.com/AmazonS3/latest/API/sig-v4-authenticating-requests.html) by the `Authorization` header method.") { args ->
            // The checks of OPA's `builtinAWSSigV4SignReq`, in its order and with its messages and operand numbers.
            val req = args.obj(0)
            val cfg = args[1] as? Obj ?: throw typeError(1, args[1], "object")
            val missingCfg = requiredConfig.filter { cfg[it] == null }
            if (missingCfg.isNotEmpty()) throw OperandTypeException("operand 2 missing required AWS config parameters(s): ${stringSet(missingCfg)}")
            val badCfg = requiredConfig.filter { cfg[it] !is Str }
            if (badCfg.isNotEmpty()) throw OperandTypeException("operand 2 invalid values for required AWS config parameters(s): ${stringSet(badCfg)}")
            val ts = args[2] as? Num ?: throw typeError(1, args[2], "number")
            // OPA reads the text of the number as an int64 (`Number.Int64`), so "-1e9" is not a timestamp.
            val nanos = ts.toInt64OrNull() ?: throw OperandTypeException("operand 3 could not convert time_ns value into a unix timestamp")
            validateHttpRequestOperand(req)
            req["headers"]?.let { if (it !is Obj) throw typeError(0, it, "object") }
            val badReq = listOf("url", "method").filter { req[it] !is Str }
            if (badReq.isNotEmpty()) throw OperandTypeException("operand 1 invalid values for required request parameters(s): ${stringSet(badReq)}")
            val url = try { GoUrl.parse(req["url"] as Str) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message ?: "invalid url") }
            val disablePayloadSigning = when (val d = cfg["disable_payload_signing"]) {
                null -> false
                is Bool -> d.value
                else -> throw OperandTypeException("operand 2 invalid value for 'disable_payload_signing' in AWS config")
            }
            val now = Instant.ofEpochSecond(Math.floorDiv(nanos, 1_000_000_000L), Math.floorMod(nanos, 1_000_000_000L)).atZone(ZoneOffset.UTC)

            fun c(k: String) = (cfg[k] as Str).value
            val accessKey = c("aws_access_key"); val secret = c("aws_secret_access_key")
            val service = c("aws_service"); val region = c("aws_region")
            val token = (cfg["aws_session_token"] as? Str)?.value ?: ""

            val method = (req["method"] as Str).value // OPA signs the method in the form that the request gives.
            val body: ByteArray = when {
                req["raw_body"] is Str -> (req["raw_body"] as Str).value.toByteArray()
                req["body"] != null -> JsonWriter.write(req["body"]!!).toString().toByteArray()
                else -> ByteArray(0)
            }

            val headers = sortedMapOf<String, MutableList<String>>()
            (req["headers"] as? Obj)?.entries?.forEach { (k, v) ->
                headers.getOrPut((k as? Str)?.value ?: k.toString()) { ArrayList() } += (v as? Str)?.value ?: v.toString()
            }
            val contentSha = if (disablePayloadSigning) "UNSIGNED-PAYLOAD" else hex(sha256(body))
            val awsHeaders = linkedMapOf<String, String>()
            awsHeaders["x-amz-content-sha256"] = contentSha
            if ("x-amz-content-sha256" !in headers) headers["x-amz-content-sha256"] = mutableListOf(contentSha)
            if (token.isNotEmpty()) { headers["x-amz-security-token"] = mutableListOf(token); awsHeaders["x-amz-security-token"] = token }
            val amzDate = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").format(now)
            val date = DateTimeFormatter.ofPattern("yyyyMMdd").format(now)
            headers["x-amz-date"] = mutableListOf(amzDate); awsHeaders["x-amz-date"] = amzDate
            headers["host"] = mutableListOf(url.host.value); awsHeaders["host"] = url.host.value

            val canonical = StringBuilder()
            canonical.append(method).append('\n')
            canonical.append((if (url.rawPath.value.isEmpty()) url.path else url.rawPath).value).append('\n')
            canonical.append(url.rawQuery.value).append('\n')
            for ((k, v) in headers) canonical.append(k).append(':').append(v.joinToString(",")).append('\n')
            canonical.append('\n')
            val signedHeaders = headers.keys.joinToString(";")
            canonical.append(signedHeaders).append('\n')
            canonical.append(contentSha)

            val scope = "$date/$region/$service/aws4_request"
            val stringToSign = "AWS4-HMAC-SHA256\n$amzDate\n$scope\n" + hex(sha256(canonical.toString().toByteArray()))
            val kDate = hmac("AWS4$secret".toByteArray(), date)
            val kSigning = hmac(hmac(hmac(kDate, region), service), "aws4_request")
            val signature = hex(hmac(kSigning, stringToSign))
            val auth = "AWS4-HMAC-SHA256 Credential=$accessKey/$scope,SignedHeaders=$signedHeaders,Signature=$signature"

            var outHeaders = (req["headers"] as? Obj) ?: Obj.EMPTY
            outHeaders = outHeaders.with(Str("Authorization"), Str(auth))
            for ((k, v) in awsHeaders) outHeaders = outHeaders.with(Str(k), Str(v))
            req.with(Str("headers"), outHeaders)
        },
    )
}
