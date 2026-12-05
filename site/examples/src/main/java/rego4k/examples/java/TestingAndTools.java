package rego4k.examples.java;

import rego4k.Rego;
import rego4k.bundles.Bundle;
import rego4k.opa.Toolchain;
import rego4k.opa.capabilities.DataResponse;
import rego4k.opa.capabilities.EvalOptions;
import rego4k.opa.capabilities.Evaluation;
import rego4k.opa.embedded.EmbeddedToolchainKt;
import rego4k.testing.TestResult;
import rego4k.testing.TestRunner;
import rego4k.testing.TestRunnerKt;
import rego4k.testing.files.PolicyFiles;
import rego4k.testing.reports.PrettyReport;
import rego4k.values.Bool;
import rego4k.values.Value;

import java.nio.file.Path;
import java.util.List;

/**
 * Demonstrates Java ergonomics for {@link TestRunner} and the {@link Toolchain} capabilities.
 *
 * <p>Good: {@link PolicyFiles#read}, {@link PrettyReport#text}, and {@link Evaluation} work with
 * standard JDK types, and {@link EvalOptions} has a no-argument constructor.
 *
 * <p>Bad: {@code TestRunner.Companion.invoke} requires all 5 positional arguments and takes
 * {@code kotlin.text.Regex} instead of {@code java.util.regex.Pattern}, {@link TestRunnerKt#run}
 * and {@link EmbeddedToolchainKt#embedded} are {@code *Kt} extension functions, and
 * {@link Evaluation#data} requires an explicit {@link EvalOptions}.
 */
public final class TestingAndTools {
    private TestingAndTools() {
    }

    /**
     * Runs the Rego tests in {@code policiesDir} and formats the {@code opa test -v} report.
     */
    public static TestRunSummary runRegoTests(Path policiesDir) {
        Rego rego = EngineAndQueries.standardEngine();
        TestRunner runner = TestRunner.Companion.invoke(
            rego,
            null,
            false,
            true,
            Runtime.getRuntime().availableProcessors()
        );
        Bundle bundle = PolicyFiles.INSTANCE.read(policiesDir);
        List<TestResult> results = TestRunnerKt.run(runner, bundle);
        String report = PrettyReport.INSTANCE.text(results, true);
        return new TestRunSummary(results, report);
    }

    /**
     * Evaluates an entrypoint through the {@link Evaluation} capability of {@link Toolchain}.
     */
    public static boolean evaluateWithToolchain(Path policiesDir, Value input) {
        Rego rego = EngineAndQueries.standardEngine();
        Evaluation engine = EmbeddedToolchainKt.embedded(Toolchain.Companion, rego);
        Bundle bundle = Bundle.Companion.read(policiesDir);
        DataResponse response = engine.data(bundle, "authz/allow", input, new EvalOptions());
        return Bool.Companion.getTRUE().equals(response.getResult());
    }

    /** Results and formatted report of a Rego test run. */
    public record TestRunSummary(List<TestResult> results, String report) {
    }
}
