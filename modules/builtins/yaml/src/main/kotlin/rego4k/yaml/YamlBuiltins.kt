@file:JvmName("YamlBuiltins")

package rego4k.yaml

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.yaml.decoding.Decoder
import rego4k.yaml.decoding.normalize
import rego4k.yaml.decoding.toJsonValue
import rego4k.yaml.encoding.marshal
import rego4k.yaml.nodes.checkUtf8
import rego4k.yaml.nodes.firstDocument
import rego4k.optins.Rego4kVolatile

@OptIn(Rego4kVolatile::class)
private val yamlBuiltins = Builtins.of(
    Builtin.Pure("yaml.unmarshal", Type.function("x" to ScalarType.STRING, result = "y" to Type.ANY), description = "Deserializes the input string.") { args -> unmarshal(args.strValue(0)) },
    Builtin.Pure("yaml.marshal", Type.function("x" to Type.ANY, result = "y" to ScalarType.STRING), description = "Serializes the input term to YAML.") { args -> Str(marshal(args[0])) },
    Builtin.Pure("yaml.is_valid", Type.function("x" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Verifies the input string is a valid YAML document.") { args ->
        val s = args[0] as? Str ?: return@Pure Bool.FALSE
        Bool(try { unmarshal(s); true } catch (_: BuiltinException) { false })
    },
)

/**
 * The value of the first YAML document in [text], as OPA gives it: go-yaml v3 decodes the document, then OPA
 * converts the result to JSON text and decodes the text. The other documents must be well-formed too.
 */
@OptIn(Rego4kVolatile::class)
@Rego4kVolatile fun unmarshal(text: Str): Value {
    checkUtf8(text)
    val document = firstDocument(text.value) ?: return Null
    normalize(document)
    return toJsonValue(Decoder().decodeDocument(document))
}

/**
 * The `yaml.*` builtins of OPA: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`. They use snakeyaml, so they
 * are in their own module: an application that does not need YAML does not get the dependency.
 *
 * Other parts of rego4k use `yaml.unmarshal` if the engine has it: the parser reads `# METADATA` blocks with it
 * (without it, such a block is a parse error), and `http.send` decodes YAML responses with it.
 *
 * ```
 * Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)
 * ```
 */
val Builtins.Companion.yaml: Builtins get() = yamlBuiltins

/** The `yaml.*` builtins of OPA, for callers that do not use Kotlin companion extensions. */
fun yaml(): Builtins = Builtins.yaml
