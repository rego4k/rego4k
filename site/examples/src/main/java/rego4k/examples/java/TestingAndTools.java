package rego4k.examples.java;

import rego4k.Rego;
import rego4k.bundles.Bundle;
import rego4k.opa.capabilities.DataResponse;
import rego4k.opa.capabilities.EvalOptions;
import rego4k.opa.capabilities.Evaluation;
import rego4k.opa.embedded.EmbeddedToolchain;
import rego4k.testing.TestResult;
import rego4k.testing.TestRunner;
import rego4k.testing.files.PolicyFiles;
import rego4k.testing.reports.PrettyReport;
import rego4k.values.Bool;
import rego4k.values.Value;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Demonstrates Java ergonomics for {@link TestRunner} and the {@link Evaluation} capability.
 */
public final class TestingAndTools {
    private TestingAndTools() {
    }

    /**
     * Runs the Rego tests in {@code policiesDir} and formats the {@code opa test -v} report.
     */
    public static TestRunSummary runRegoTests(Path policiesDir) {
        Rego rego = EngineAndQueries.standardEngine();
        TestRunner runner = TestRunner.create(rego, Pattern.compile(".*authz.*"), false, true);
        Bundle bundle = PolicyFiles.read(policiesDir);
        List<TestResult> results = runner.runBundle(bundle);
        String report = PrettyReport.text(results, true);
        return new TestRunSummary(results, report);
    }

    /**
     * Evaluates an entrypoint through the {@link Evaluation} capability of {@link EmbeddedToolchain}.
     */
    public static boolean evaluateWithToolchain(Path policiesDir, Value input) {
        Rego rego = EngineAndQueries.standardEngine();
        Evaluation engine = new EmbeddedToolchain(rego);
        Bundle bundle = Bundle.read(policiesDir);
        DataResponse response = engine.data(bundle, "authz/allow", input, new EvalOptions());
        return Bool.TRUE.equals(response.getResult());
    }

    /** Results and formatted report of a Rego test run. */
    public record TestRunSummary(List<TestResult> results, String report) {
    }
}
