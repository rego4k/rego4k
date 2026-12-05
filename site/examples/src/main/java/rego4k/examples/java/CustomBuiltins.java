package rego4k.examples.java;

import org.http4k.core.Response;
import org.http4k.core.Status;
import rego4k.Rego;
import rego4k.builtins.Builtin;
import rego4k.builtins.BuiltinArgs;
import rego4k.builtins.Builtins;
import rego4k.evaluator.QueryResult;
import rego4k.httpsend.HttpSendBuiltins;
import rego4k.re2.Re2Engine;
import rego4k.stdlib.PureBuiltins;
import rego4k.types.FunctionType;
import rego4k.types.ScalarType;
import rego4k.types.Type;
import rego4k.values.Bool;
import rego4k.values.Num;
import rego4k.values.Str;
import rego4k.values.Value;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Demonstrates Java ergonomics for defining custom pure, provided, and impure builtins and for
 * configuring {@code http.send} in memory.
 */
public final class CustomBuiltins {
    private CustomBuiltins() {
    }

    /**
     * Defines and calls a custom pure builtin {@code greetings.hello(name)}.
     */
    public static Value callPureBuiltin(Value input) {
        // example java-custom-builtin
        FunctionType signature = Type.function(
            List.of(ScalarType.STRING),
            ScalarType.STRING
        );
        Builtin.Pure hello = Builtin.Pure.of(
            "greetings.hello",
            signature,
            (ctx, args) -> new Str("hello " + BuiltinArgs.str(args, 0))
        );
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE).plus(hello);
        Rego.Policy policy = Rego.create(builtins).compile(
            "greetings.rego",
            "package greetings\n\nmessage := greetings.hello(input.name)\n"
        );
        Value message = policy.eval("data.greetings.message", input);
        // example end
        return message;
    }

    /**
     * Defines and calls a custom provided builtin {@code office.open()} that reads the query time.
     */
    public static QueryResult callProvidedBuiltin(Instant at) {
        FunctionType signature = Type.function(List.of(), ScalarType.BOOLEAN);
        Builtin.Provided open = Builtin.Provided.of(
            "office.open",
            signature,
            (ctx, args) -> {
                int hour = ctx.getTime().atZone(ZoneOffset.UTC).getHour();
                return Bool.of(hour >= 9 && hour <= 17);
            }
        );
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE).plus(open);
        Rego.Policy policy = Rego.create(builtins).compile(
            "office.rego",
            "package office\n\nallow if office.open()\n"
        );
        return policy.prepare("data.office.allow")
            .query()
            .timestamp(at)
            .execute();
    }

    /**
     * Defines and calls a custom impure builtin {@code dice.fixed()}.
     */
    public static QueryResult callImpureBuiltin() {
        Builtin.Impure dice = Builtin.Impure.of(
            "dice.fixed",
            Type.function(List.of(), ScalarType.NUMBER),
            (ctx, args) -> new Num(4)
        );
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE).plus(dice);
        Rego.Policy policy = Rego.create(builtins).compile(
            "dice.rego",
            "package dice\n\nroll := dice.fixed()\n"
        );
        return policy.prepare("data.dice.roll").result();
    }

    /**
     * Calls {@code http.send} against an in-memory http4k handler with no network.
     */
    public static Object callInMemoryHttpSend() {
        Builtins builtins = PureBuiltins.stdlib(Re2Engine.INSTANCE)
            .plus(HttpSendBuiltins.httpSend(request -> Response.Companion.create(Status.OK)
                .header("Content-Type", "application/json")
                .body("{\"manager\":\"bob\"}")));
        Rego.Policy policy = Rego.create(builtins).compile(
            "staff.rego",
            "package staff\n\nmanager := http.send({\"method\": \"GET\", \"url\": \"https://directory/staff/alice\"}).body.manager\n"
        );
        Value manager = policy.eval("data.staff.manager");
        return manager == null ? null : manager.toJava();
    }
}
