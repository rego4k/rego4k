package rego4k.yaml.nodes

import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.common.ScalarStyle
import org.snakeyaml.engine.v2.events.AliasEvent
import org.snakeyaml.engine.v2.events.DocumentStartEvent
import org.snakeyaml.engine.v2.events.Event
import org.snakeyaml.engine.v2.events.MappingStartEvent
import org.snakeyaml.engine.v2.events.NodeEvent
import org.snakeyaml.engine.v2.events.ScalarEvent
import org.snakeyaml.engine.v2.events.SequenceEndEvent
import org.snakeyaml.engine.v2.events.SequenceStartEvent
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException
import org.snakeyaml.engine.v2.exceptions.ReaderException
import org.snakeyaml.engine.v2.parser.ParserImpl
import org.snakeyaml.engine.v2.scanner.ScannerImpl
import org.snakeyaml.engine.v2.scanner.StreamReader
import rego4k.builtins.BuiltinException
import rego4k.yaml.scalars.MAP_TAG
import rego4k.yaml.scalars.MERGE_TAG
import rego4k.yaml.scalars.SEQ_TAG
import rego4k.yaml.scalars.STR_TAG
import rego4k.yaml.scalars.resolve
import rego4k.yaml.scalars.shortTag
import kotlin.jvm.optionals.getOrNull
import rego4k.optins.Rego4kVolatile

/**
 * The first document of the YAML stream [text], as go-yaml's parser makes it, or null if the stream has no document.
 * As in OPA, the other documents must be well-formed too.
 *
 * libyaml reads a NEL (U+0085) as a line break, as YAML 1.1 says, and reads it as a line feed. snakeyaml follows
 * YAML 1.2, where a NEL is not a line break. Thus snakeyaml gets a line feed for each NEL, or a carriage return after
 * a carriage return, because a carriage return and a line feed are one line break.
 */
@OptIn(Rego4kVolatile::class)
fun firstDocument(text: String): Node? = try {
    DocumentParser(text.replace(NEL_AFTER_CR, "\r").replace('\u0085', '\n')).firstDocument()
} catch (e: MarkedYamlEngineException) {
    throw parseError(e)
} catch (_: ReaderException) {
    throw BuiltinException("yaml: control characters are not allowed")
}

private val NEL_AFTER_CR = Regex("(?<=\r)\u0085")

private fun String.hasLoneSurrogate() = indices.any { i ->
    this[i].isHighSurrogate() && getOrNull(i + 1)?.isLowSurrogate() != true || this[i].isLowSurrogate() && getOrNull(i - 1)?.isHighSurrogate() != true
}

/** Makes the [Node]s from the events of snakeyaml's parser. */
@OptIn(Rego4kVolatile::class)
private class DocumentParser(text: String) {
    private val events = ParserImpl(SETTINGS, LibyamlScanner(ScannerImpl(SETTINGS, StreamReader(SETTINGS, text))))

    /** The anchored nodes by name. As in go-yaml, an anchor of a document stays for the next documents. */
    private val anchors = HashMap<String, Node>()

    fun firstDocument(): Node? {
        events.next()
        var first: Node? = null
        while (events.peekEvent() is DocumentStartEvent) {
            events.next()
            val node = node(events.next())
            events.next()
            if (first == null) first = node
        }
        return first
    }

    /**
     * The node that starts with [event]. A [DeepRecursiveFunction] keeps the nested calls on the heap, not on the
     * stack, so a document can have any depth of nesting. OPA rejects a depth of more than 10000, and rego4k accepts it.
     */
    private val node = DeepRecursiveFunction<Event, Node> { event ->
        val line = event.startMark.getOrNull()?.line?.plus(1) ?: 0
        when (event) {
            is AliasEvent -> {
                val name = event.alias.value
                Node.Alias(name, anchors[name] ?: throw BuiltinException("yaml: unknown anchor '$name' referenced"), line)
            }
            is ScalarEvent -> {
                if (event.value.hasLoneSurrogate()) {
                    // snakeyaml decodes the escape `\uD800`, but libyaml rejects a surrogate.
                    throw parseError("found invalid Unicode character escape code", line - 1, line - 1, scanner = true)
                }
                val plain = event.scalarStyle == ScalarStyle.PLAIN
                val explicitTag = event.tag.getOrNull()?.takeIf { it != "!" }
                val tag = when {
                    explicitTag != null -> shortTag(explicitTag)
                    !plain -> STR_TAG
                    event.value == "<<" -> MERGE_TAG
                    else -> resolve("", event.value).tag
                }
                anchored(event, Node.Scalar(tag, event.value, plain, explicitTag != null, line))
            }
            is SequenceStartEvent -> {
                val sequence = anchored(event, Node.Sequence(tag(event.tag.getOrNull(), SEQ_TAG), mutableListOf(), line))
                while (events.peekEvent() !is SequenceEndEvent) sequence.items.add(callRecursive(events.next()))
                events.next()
                sequence
            }
            is MappingStartEvent -> {
                val mapping = anchored(event, Node.Mapping(tag(event.tag.getOrNull(), MAP_TAG), mutableListOf(), line))
                while (events.peekEvent() is NodeEvent) mapping.entries.add(Node.Entry(callRecursive(events.next()), callRecursive(events.next())))
                events.next()
                mapping
            }
            else -> error("unexpected event $event")
        }
    }

    private fun tag(explicit: String?, default: String) = explicit?.takeIf { it != "!" }?.let { shortTag(it) } ?: default

    private fun <N : Node> anchored(event: NodeEvent, node: N): N {
        event.anchor.getOrNull()?.let { anchors[it.value] = node }
        return node
    }

    companion object {
        /** snakeyaml has limits that go-yaml does not have. go-yaml limits the aliases when it decodes. */
        private val SETTINGS = LoadSettings.builder().setCodePointLimit(Int.MAX_VALUE).setMaxAliasesForCollections(Int.MAX_VALUE).build()
    }
}
