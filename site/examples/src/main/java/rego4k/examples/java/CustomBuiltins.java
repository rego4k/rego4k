package rego4k.examples.java;

import rego4k.Rego;
import rego4k.builtins.ArgumentsKt;
import rego4k.builtins.Builtin;
import rego4k.builtins.Builtins;
import rego4k.builtins.contexts.ImpureCalls;
import rego4k.builtins.contexts.PrintHook;
import rego4k.budgets.Budget;
import rego4k.evaluator.QueryResult;
import rego4k.re2.Re2Engine;
import rego4k.stdlib.StdlibKt;
import rego4k.types.FunctionType;
import rego4k.types.ScalarType;
import rego4k.types.Type;
import rego4k.values.Bool;
import rego4k.values.Obj;
import rego4k.values.Str;
import rego4k.values.Value;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;

/**
 * Demonstrates Java ergonomics for defining custom pure and provided builtins.
 *
 * <p>Good: user builtins participate in the same pure/provided/impure model as standard builtins,
 * and {@code ProvidedBuiltinContext.getTime()} returns a {@link Instant} while recording the read.
 *
 * <p>Bad: {@code Builtin.Pure.Companion.invoke} takes 5 arguments with no {@code @JvmOverloads},
 * {@code Type.Companion.function} loses Java varargs because {@code result} comes after
 * {@code vararg args}, {@code ScalarType} constants live on {@code Companion}, the receiver
 * context becomes an extra lambda parameter, and argument helpers live on {@link ArgumentsKt}.
 */
public final class CustomBuiltins {
    private CustomBuiltins() {
    }

    /**
     * Defines and calls a custom pure builtin {@code greetings.hello(name)}.
     */
    public static Value callPureBuiltin(Value input) {
        FunctionType signature = Type.Companion.function(
            new Type[]{ScalarType.Companion.getSTRING()},
            ScalarType.Companion.getSTRING()
        );
        Builtin.Pure hello = Builtin.Pure.Companion.invoke(
            "greetings.hello",
            signature,
            Set.of(),
            null,
            (ctx, args) -> new Str("hello " + ArgumentsKt.str(args, 0))
        );
        Builtins builtins = StdlibKt.stdlib(Builtins.Pure.INSTANCE, Re2Engine.INSTANCE).plus(hello);
        Rego rego = regoWithBuiltins(builtins);
        Rego.Policy policy = EngineAndQueries.compileStringBypassingCache(
            rego,
            "greetings.rego",
            "package greetings\n\nmessage := greetings.hello(input.name)\n"
        );
        return policy.eval("data.greetings.message", input, Obj.Companion.getEMPTY());
    }

    /**
     * Defines and calls a custom provided builtin {@code office.open()} that reads the query time.
     */
    public static QueryResult callProvidedBuiltin(Instant at) {
        FunctionType signature = Type.Companion.function(
            new Type[0],
            ScalarType.Companion.getBOOLEAN()
        );
        Builtin.Provided open = Builtin.Provided.Companion.invoke(
            "office.open",
            signature,
            Set.of(),
            null,
            (ctx, args) -> {
                int hour = ctx.getTime().atZone(ZoneOffset.UTC).getHour();
                return Bool.Companion.invoke(hour >= 9 && hour <= 17);
            }
        );
        Builtins builtins = StdlibKt.stdlib(Builtins.Pure.INSTANCE, Re2Engine.INSTANCE).plus(open);
        Rego rego = regoWithBuiltins(builtins);
        Rego.Policy policy = EngineAndQueries.compileStringBypassingCache(
            rego,
            "office.rego",
            "package office\n\nallow if office.open()\n"
        );
        return policy.prepare("data.office.allow").result(
            null,
            Obj.Companion.getEMPTY(),
            false,
            at,
            ZoneId.of("UTC"),
            Obj.Companion.getEMPTY(),
            null,
            ImpureCalls.Companion.getLIVE(),
            PrintHook.Companion.getNONE(),
            Budget.Companion.getUNLIMITED()
        );
    }

    private static Rego regoWithBuiltins(Builtins builtins) {
        Builtins withMetadata = builtins.plus(rego4k.RegoKt.getMetadataBuiltins());
        return Rego.Companion.invoke(
            builtins,
            rego4k.parser.grammar.Parser.Companion.invoke(builtins, rego4k.parser.grammar.MetadataBlocks.ANNOTATIONS),
            rego4k.compiler.Compiler.Companion.invoke(withMetadata.getTypes(), builtins.getGenerative()),
            rego4k.evaluator.Evaluator.Companion.invoke(),
            rego4k.caches.RegoCache.Companion.getNONE(),
            java.time.InstantSource.system(),
            ZoneId.systemDefault(),
            Obj.Companion.getEMPTY(),
            Budget.Companion.getUNLIMITED(),
            false
        );
    }
}
