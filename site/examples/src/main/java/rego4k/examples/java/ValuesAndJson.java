package rego4k.examples.java;

import org.http4k.format.Moshi;
import rego4k.encodings.JsonReader;
import rego4k.encodings.JsonWriter;
import rego4k.http4k.Http4kJson;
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
 */
public final class ValuesAndJson {
    private ValuesAndJson() {
    }

    /**
     * Builds a nested {@link Value} from standard Java collections.
     */
    public static Value inputFromJavaCollections() {
        // example java-values
        Value input = Value.of(Map.of(
            "method", "GET",
            "user", Map.of(
                "name", "alice",
                "roles", Set.of("viewer"),
                "age", 42
            ),
            "path", List.of("reports", 7)
        ));
        // example end
        return input;
    }

    /**
     * Builds typed {@link Value} instances directly.
     */
    public static Obj directValueConstruction() {
        return Obj.EMPTY
            .with(new Str("active"), Bool.TRUE)
            .with(new Str("score"), new Num(10))
            .with(new Str("tags"), new Arr(new Str("a"), new Str("b")))
            .with(new Str("note"), Null.INSTANCE);
    }

    /**
     * Describes any {@link Value} with a Java 21 exhaustive {@code switch}.
     */
    // example java-switch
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
    // example end

    /**
     * Converts a {@link Value} to plain Java collections and scalars.
     */
    public static Object toPlainJavaData(Value value) {
        return value.toJava();
    }

    /**
     * Parses JSON text with core {@link JsonReader} and writes it back with {@link JsonWriter}.
     */
    public static String coreJsonRoundTrip(String json) {
        // example java-json
        Value value = JsonReader.parse(json);
        String text = JsonWriter.write(value).toString();
        // example end
        return text;
    }

    /**
     * Parses and serializes JSON through {@code rego4k-http4k-json} and Moshi.
     */
    public static String moshiRoundTrip(String json) {
        Value value = Http4kJson.parseValue(Moshi.INSTANCE, json);
        return Moshi.INSTANCE.compact(Http4kJson.fromValue(Moshi.INSTANCE, value));
    }
}
