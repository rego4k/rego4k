package rego4k.examples.java;

import org.http4k.format.Moshi;
import rego4k.encodings.JsonReader;
import rego4k.encodings.JsonWriter;
import rego4k.http4k.JsonNodesKt;
import rego4k.values.Arr;
import rego4k.values.Bool;
import rego4k.values.Null;
import rego4k.values.Num;
import rego4k.values.Obj;
import rego4k.values.SetV;
import rego4k.values.Str;
import rego4k.values.Value;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Demonstrates Java ergonomics for {@link Value}, JSON conversion, and Java 21 pattern matching.
 *
 * <p>Good: {@link Value} is a real JVM sealed class ({@code PermittedSubclasses}), so Java 21
 * exhaustive {@code switch} expressions work with no {@code default} branch.
 * {@code Value.Companion.of(Object)} converts standard Java maps, lists, sets, and scalars
 * recursively, and {@link JsonReader} works with no external JSON library.
 *
 * <p>Bad: {@code Companion} and {@code INSTANCE} prefixes appear on almost every call,
 * {@link JsonWriter#write} requires all 3 arguments, {@link Value#toKotlin()} has a Kotlin-specific
 * name for Java data, and {@code rego4k-http4k-json} uses {@code *Kt} extension functions.
 */
public final class ValuesAndJson {
    private ValuesAndJson() {
    }

    /**
     * Builds a nested {@link Value} from standard Java collections.
     *
     * <p>Good: {@code Value.Companion.of(Object)} accepts {@link Map}, {@link List}, {@link Set},
     * {@link String}, numbers, and booleans without {@code kotlin.Pair}.
     * Bad: every static factory lives on {@code Value.Companion} instead of {@code Value}.
     */
    public static Value inputFromJavaCollections() {
        return Value.Companion.of(Map.of(
            "method", "GET",
            "user", Map.of(
                "name", "alice",
                "roles", Set.of("viewer"),
                "age", 42
            ),
            "path", List.of("reports", 7)
        ));
    }

    /**
     * Builds typed {@link Value} instances directly.
     *
     * <p>Good: {@link Str}, {@link Num}, and {@link Arr} have public constructors, and
     * {@link Obj#with} is a clean immutable update.
     * Bad: {@link Bool} has a private constructor, so Java uses {@code Bool.Companion.getTRUE()} or
     * {@code Bool.Companion.invoke(true)}, and {@link Null} uses {@code Null.INSTANCE}.
     */
    public static Obj directValueConstruction() {
        return Obj.Companion.getEMPTY()
            .with(new Str("active"), Bool.Companion.getTRUE())
            .with(new Str("score"), new Num(10))
            .with(new Str("tags"), new Arr(new Str("a"), new Str("b")))
            .with(new Str("note"), Null.INSTANCE);
    }

    /**
     * Describes any {@link Value} with a Java 21 exhaustive {@code switch}.
     *
     * <p>Good: Kotlin compiles {@code sealed class Value} with JVM {@code PermittedSubclasses}, so
     * {@code javac} checks exhaustiveness across all 7 subtypes with no {@code default} branch.
     */
    public static String describe(Value value) {
        return switch (value) {
            case Null ignored -> "null";
            case Bool b -> "bool:" + b.getValue();
            case Num n -> "num:" + n.getText();
            case Str s -> "str:" + s.getValue();
            case Arr a -> "arr:" + a.getSize();
            case Obj o -> "obj:" + o.getSize();
            case SetV s -> "set:" + s.getSize();
        };
    }

    /**
     * Converts a {@link Value} to plain Java collections and scalars.
     *
     * <p>Good: the result uses standard JDK types ({@link Map}, {@link List}, {@link Set},
     * {@link java.math.BigDecimal}, {@link String}, {@link Boolean}).
     * Bad: the method name {@code toKotlin()} reads oddly in Java code.
     */
    public static Object toPlainJavaData(Value value) {
        return value.toKotlin();
    }

    /**
     * Parses JSON text with core {@link JsonReader} and writes it back with {@link JsonWriter}.
     *
     * <p>Bad: {@code JsonWriter.INSTANCE.write} has no {@code @JvmOverloads}, so Java must pass a
     * {@link StringBuilder} and {@code escapeHtml} explicitly.
     */
    public static String coreJsonRoundTrip(String json) {
        Value value = JsonReader.Companion.parse(json);
        return JsonWriter.INSTANCE.write(value, new StringBuilder(), true).toString();
    }

    /**
     * Parses and serializes JSON through {@code rego4k-http4k-json} and Moshi.
     *
     * <p>Bad: callers must find {@link JsonNodesKt} and pass {@code Moshi.INSTANCE} as the receiver.
     */
    public static String moshiRoundTrip(String json) {
        Value value = JsonNodesKt.parseValue(Moshi.INSTANCE, json);
        return Moshi.INSTANCE.compact(JsonNodesKt.fromValue(Moshi.INSTANCE, value));
    }
}
