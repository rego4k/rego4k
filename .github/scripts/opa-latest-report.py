"""
Writes the report of the job `compatibility` in `.github/workflows/opa-latest.yml`, in Markdown, to standard output.
The job runs the checks of rego4k against a release of OPA that is not the pinned version (`opaVersion`).

Arguments: the version of the release, and the outcomes of the steps `tests`, `fuzz-gate` and `fuzz`, for example
`v1.24.0 success failure success`. Run the script in the root of the repository, after these steps.
The exit code is 1 if a step failed. Then rego4k is not compatible with the release.
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ElementTree

SUITES = pathlib.Path("modules/builtins/stdlib-impure/build/opa-tests")
CONFORMANCE_REPORT = pathlib.Path("modules/builtins/stdlib-impure/build/opa-report.tsv")
TEST_RESULTS = ["modules/**/build/test-results/test/*.xml", "verification/**/build/test-results/test/*.xml"]
FUZZ_GATE_LOG = pathlib.Path("build/opa-latest/fuzz-gate.txt")
FUZZ_REPORT = pathlib.Path("build/fuzz-nightly")
MAX_LINES = 100


def pinned_version():
    """The version of OPA in `gradle.properties`."""
    lines = pathlib.Path("gradle.properties").read_text().splitlines()
    return next(line.split("=", 1)[1].strip() for line in lines if line.startswith("opaVersion="))


def failed_cases():
    """The failed conformance cases, as a map from (YAML file below the suite, note) to the detail of the failure.
    The test runs each case more than one time, with a prefix before its id (for example `re2:`). The map has each case one time."""
    cases = {}
    if not CONFORMANCE_REPORT.is_file():
        return cases
    for line in CONFORMANCE_REPORT.read_text().splitlines():
        status, case_id, note, detail = (line.split("\t") + ["", "", ""])[:4]
        if status == "FAIL":
            file = re.sub(r"^\w+:", "", case_id).split("#")[0]
            cases.setdefault((file, note), detail)
    return cases


def has_note(file, note):
    """True if the YAML file has a case with this note."""
    pattern = re.compile(r"^\s*-?\s*note:\s*['\"]?" + re.escape(note) + r"['\"]?\s*$", re.MULTILINE)
    return file.is_file() and pattern.search(file.read_text()) is not None


def kind_of_case(file, note, version, pinned):
    """`new`, `changed` or `unchanged`: the case in the suite of the release, compared with the suite of the pinned version.
    A case that is in neither suite is a case of rego4k."""
    new, old = SUITES / version / file, SUITES / pinned / file
    if not new.is_file():
        return "rego4k"
    if not has_note(old, note):
        return "new"
    return "unchanged" if old.read_bytes() == new.read_bytes() else "changed"


def failed_tests():
    """The failed tests other than the conformance cases, as lines `class > test: message`."""
    lines = []
    for pattern in TEST_RESULTS:
        for path in sorted(pathlib.Path(".").glob(pattern)):
            for case in ElementTree.parse(path).getroot().iter("testcase"):
                failure = case.find("failure")
                if failure is None:
                    failure = case.find("error")
                if failure is not None and not case.get("classname", "").endswith("OpaConformanceTest"):
                    message = (failure.get("message") or "").strip().splitlines()[:1]
                    lines.append(f"`{case.get('classname')}` > `{case.get('name')}`: {''.join(message)[:300]}")
    return lines


def bullets(lines):
    """A Markdown list of the first MAX_LINES lines."""
    more = [f"- ... and {len(lines) - MAX_LINES} more. See the artifact `opa-latest`."] if len(lines) > MAX_LINES else []
    return "\n".join([f"- {line}" for line in lines[:MAX_LINES]] + more)


def conformance(version, pinned):
    cases = failed_cases()
    if not cases:
        return "No conformance case failed."
    titles = {
        "new": f"New cases: the suite of OPA {pinned} does not have them.",
        "changed": f"Changed cases: the YAML file is different in OPA {pinned}.",
        "unchanged": f"Unchanged cases: the YAML file is the same in OPA {pinned}. Examine the harness.",
        "rego4k": "Cases of rego4k.",
    }
    groups = {kind: [] for kind in titles}
    for (file, note), detail in sorted(cases.items()):
        groups[kind_of_case(file, note, version, pinned)].append(f"`{file}` `{note}`: {detail[:300]}")
    parts = [f"{len(cases)} conformance cases failed."]
    for kind, lines in groups.items():
        if lines:
            parts.append(f"**{titles[kind]}** ({len(lines)})\n\n{bullets(lines)}")
    return "\n\n".join(parts)


def tests(outcome):
    lines = failed_tests()
    if lines:
        return f"{len(lines)} other tests failed. They compare rego4k with the opa binary, or read the suite.\n\n{bullets(lines)}"
    if outcome == "success":
        return "All the other tests passed."
    return "The step failed, but no test failed. For example, the code did not compile. See the log of the step `tests`."


def fuzz_gate(outcome, pinned):
    log = FUZZ_GATE_LOG.read_text().splitlines() if FUZZ_GATE_LOG.is_file() else []
    start = next((i for i, line in enumerate(log) if line.startswith("fuzz gate:")), len(log))
    gate_lines = [line for line in log[start:] if line.startswith("fuzz gate:") or line.startswith("  ")]
    result = "\n".join(gate_lines) or "The gate did not finish. See the log of the step `fuzz-gate`."
    head = (f"The fuzz gate compares the differences with `known-differences.txt` of OPA {pinned}. "
            "It fails for a new difference, a changed difference and a difference that is gone. "
            "A new builtin of OPA also changes the generated programs.")
    return f"{head} Outcome: {outcome}.\n\n```\n{result}\n```"


def fuzz(outcome, pinned):
    groups = sorted(FUZZ_REPORT.glob("*.yaml")) if FUZZ_REPORT.is_dir() else []
    if outcome != "success":
        return "The fuzz run did not finish. See the log of the step `fuzz`."
    if not groups:
        return "The fuzz run with the seed of the day found no difference."
    return (f"The fuzz run with the seed of the day found {len(groups)} groups of differences. "
            f"A difference can also occur with OPA {pinned}. Examine the artifact `opa-latest`.")


def main(version, tests_outcome, gate_outcome, fuzz_outcome):
    pinned = pinned_version()
    compatible = tests_outcome == gate_outcome == fuzz_outcome == "success"
    verdict = "rego4k is compatible with it." if compatible else (
        "rego4k is **not** compatible with it. See \"Update the pinned version of OPA\" in `site/content/pages/verification.md`.")
    print(f"# OPA {version}\n\nrego4k uses OPA {pinned}. OPA {version} is the latest release. {verdict}\n")
    print(f"## The conformance suite of OPA {version}\n\n{conformance(version, pinned)}\n")
    print(f"## The other tests, with the opa binary of OPA {version}\n\n{tests(tests_outcome)}\n")
    print(f"## The fuzz gate\n\n{fuzz_gate(gate_outcome, pinned)}\n")
    print(f"## The fuzz run\n\n{fuzz(fuzz_outcome, pinned)}")
    return 0 if compatible else 1


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
