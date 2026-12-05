"""
Writes the report of the job `compatibility` in `.github/workflows/opa-latest.yml`. The job runs the checks of rego4k
against a release of OPA that is not the pinned version (`opaVersion` in `gradle.properties`). See `README.md`.

Arguments: the version of the release, and the outcomes of the steps `tests`, `fuzz-gate` and `fuzz`, for example
`v1.24.0 success failure success`. `OPA_BIN` is the opa binary of the release. Run the script in the root of the
repository, after these steps. The script does these steps:
1. It finds each difference of the release from the pinned version, with a stable key.
2. It writes the line of the release in `tested-versions.tsv`.
3. It writes the page `site/content/pages/opa-latest.md`.

The exit code is 1 if a difference is not in `documented-differences.tsv`, or if a documented difference does not occur.
"""
import csv
import datetime
import json
import os
import pathlib
import re
import shlex
import subprocess
import sys
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass

HERE = pathlib.Path("verification/opa-latest")
TESTED_VERSIONS = HERE / "tested-versions.tsv"
DOCUMENTED = HERE / "documented-differences.tsv"
PAGE = pathlib.Path("site/content/pages/opa-latest.md")
SUITES = pathlib.Path("modules/builtins/stdlib-impure/build/opa-tests")
CONFORMANCE_REPORT = pathlib.Path("modules/builtins/stdlib-impure/build/opa-report.tsv")
TEST_RESULTS = ["modules/**/build/test-results/test/*.xml", "verification/**/build/test-results/test/*.xml"]
FUZZ_GATE_LOG = pathlib.Path("build/opa-latest/fuzz-gate.txt")
FUZZ_REPORT = pathlib.Path("build/fuzz-nightly")
MAX_DETAIL_LINES = 40
COLUMNS = ["version", "date", "baseline", "tests", "fuzz-gate", "fuzz", "differences", "not-documented", "stale"]


@dataclass
class Difference:
    """A difference of the release from the pinned version. The key stays the same from run to run. The command shows
    the difference. It is empty if no command can show it."""
    key: str
    what: str
    detail: str
    command: str


def pinned_version():
    """The version of OPA in `gradle.properties`."""
    lines = pathlib.Path("gradle.properties").read_text().splitlines()
    return next(line.split("=", 1)[1].strip() for line in lines if line.startswith("opaVersion="))


def one_line(text):
    """The text on one line, so that it can be a key or a field of a TSV file."""
    return re.sub(r"\s+", " ", text).strip()


def has_note(file, note):
    """True if the YAML file has a case with this note."""
    pattern = re.compile(r"^\s*-?\s*note:\s*['\"]?" + re.escape(note) + r"['\"]?\s*$", re.MULTILINE)
    return file.is_file() and pattern.search(file.read_text()) is not None


def kind_of_case(file, note, version, pinned):
    """A sentence that compares the case in the suite of the release with the suite of the pinned version."""
    new, old = SUITES / version / file, SUITES / pinned / file
    if not new.is_file():
        return "The case is a case of rego4k."
    if not has_note(old, note):
        return f"The case is new: the suite of OPA {pinned} does not have it."
    if old.read_bytes() == new.read_bytes():
        return f"The YAML file of the case is the same in OPA {pinned}. Examine the harness."
    return f"The YAML file of the case is different in OPA {pinned}."


def conformance_differences(version, pinned):
    """A difference for each failed conformance case. The test runs each case more than one time, with a prefix before
    its id (for example `re2:`). The case gets one difference."""
    found = {}
    lines = CONFORMANCE_REPORT.read_text().splitlines() if CONFORMANCE_REPORT.is_file() else []
    for line in lines:
        status, case_id, note, detail = (line.split("\t") + ["", "", ""])[:4]
        file = re.sub(r"^\w+:", "", case_id).split("#")[0]
        key = f"conformance:{file}#{one_line(note)}"
        if status == "FAIL" and key not in found:
            if (SUITES / version / file).is_file():
                command = (f"./gradlew -q :builtins-stdlib-impure:opaCase -PopaVersion={version} "
                           f"-Pnote={shlex.quote('^' + re.escape(note) + '$')}")
            else:
                command = f"./gradlew :builtins-stdlib-impure:test -PopaVersion={version} --tests rego4k.OpaConformanceTest"
            found[key] = Difference(key, f"A conformance case fails. {kind_of_case(file, note, version, pinned)}", detail, command)
    return list(found.values())


def gradle_project(result_file):
    """The Gradle path of the module of a JUnit result file, for example `:builtins-stdlib-impure` for
    `modules/builtins/stdlib-impure/build/test-results/test/TEST-x.xml`. `settings.gradle.kts` gives the names."""
    directory = str(result_file).split("/build/")[0]
    first, _, rest = directory.partition("/")
    return ":" + (rest if first in ("modules", "verification") else directory).replace("/", "-")


def test_differences(version):
    """A difference for each failed test other than the conformance cases."""
    found = []
    for pattern in TEST_RESULTS:
        for path in sorted(pathlib.Path(".").glob(pattern)):
            for case in ElementTree.parse(path).getroot().iter("testcase"):
                failure = case.find("failure")
                if failure is None:
                    failure = case.find("error")
                classname = case.get("classname", "")
                if failure is not None and not classname.endswith("OpaConformanceTest"):
                    command = f"./gradlew {gradle_project(path)}:test -PopaVersion={version} --tests {shlex.quote(classname)}"
                    found.append(Difference(f"test:{classname}#{one_line(case.get('name', ''))}", "A test fails.",
                                            failure.get("message") or failure.text or "", command))
    return found


def fuzz_gate_differences(version, pinned):
    """A difference for each new, changed and gone difference of the fuzz gate, from the output of the gate."""
    log = FUZZ_GATE_LOG.read_text().splitlines() if FUZZ_GATE_LOG.is_file() else []
    sections = {
        "new differences": "The fuzz gate finds a new difference from OPA.",
        "different outcome": f"A known difference of the fuzz gate has a different outcome than with OPA {pinned}.",
        "are gone": f"A known difference of the fuzz gate is gone. It occurs with OPA {pinned}.",
    }
    found, what = [], None
    for line in log:
        if line.startswith("fuzz gate:"):
            what = next((text for marker, text in sections.items() if marker in line), None)
        elif what and line.startswith("  "):
            name = line.strip().split("\t")[0]
            case = name.split("-", 1)[1].split("/")[0]
            command = f"./gradlew fuzz -PopaVersion={version} -Pseed=1 -Pcase={case}"
            found.append(Difference(f"fuzz-gate:{name}", what, line.strip(), command))
    return found


def builtin_names(*arguments):
    """The names of the builtins in `opa capabilities` of the opa binary in `OPA_BIN`."""
    text = subprocess.run([os.environ["OPA_BIN"], "capabilities", *arguments], check=True, capture_output=True, text=True).stdout
    return {builtin["name"] for builtin in json.loads(text)["builtins"]}


def builtin_differences(pinned):
    """A difference for each builtin of the release that OPA `pinned` does not have. rego4k has the builtins of `pinned`."""
    new = sorted(builtin_names("--current") - builtin_names("--version", pinned))
    command = '"$OPA_BIN" capabilities --current | jq \'.builtins[] | select(.name == "{}")\''
    return [Difference(f"builtin:{name}", f"A new builtin: OPA {pinned} does not have it, and rego4k does not have it.",
                       "", command.format(name)) for name in new]


def step_differences(outcomes, found):
    """A difference for each step that failed, but whose failure no other difference explains."""
    explained = {
        "tests": any(d.key.startswith(("conformance:", "test:")) for d in found),
        "fuzz-gate": any(d.key.startswith("fuzz-gate:") for d in found),
        "fuzz": False,
    }
    return [Difference(f"step:{step}", f"The step `{step}` fails, but no test and no case fails. For example, the code "
                                       f"does not compile. See the log of the step in the run of the workflow `opa-latest`.", "", "")
            for step, outcome in outcomes.items() if outcome != "success" and not explained[step]]


def documented_differences():
    """The documented differences: the reason of each key."""
    rows = [line.split("\t", 1) for line in DOCUMENTED.read_text().splitlines() if line.strip() and not line.startswith("#")]
    return {row[0]: (row[1] if len(row) > 1 else "") for row in rows}


def record(version, today, pinned, outcomes, found, undocumented, stale):
    """Writes the line of the release in `tested-versions.tsv`. A run for a version that the file has changes its line,
    but only if a result is different. Thus a run with the same results does not change the file, and the job does
    not commit. Returns all the lines."""
    rows = list(csv.DictReader(TESTED_VERSIONS.open(), delimiter="\t")) if TESTED_VERSIONS.is_file() else []
    line = {"version": version, "date": today, "baseline": pinned, **outcomes,
            "differences": str(len(found)), "not-documented": str(len(undocumented)), "stale": str(len(stale))}
    old = next((row for row in rows if row["version"] == version), None)
    if old is None:
        rows.append(line)
    elif {**old, "date": today} != line:
        rows[rows.index(old)] = line
    with TESTED_VERSIONS.open("w", newline="") as file:
        writer = csv.DictWriter(file, COLUMNS, delimiter="\t", lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    return rows


def code(text):
    """The text as Markdown inline code. The fence is longer than each run of backticks in the text."""
    fence = "`" * (max(map(len, re.findall("`+", text)), default=0) + 1)
    return f"{fence} {text} {fence}" if fence != "`" else f"`{text}`"


def block(language, text):
    """The text as a fenced block of Markdown."""
    fence = "`" * max(3, max(map(len, re.findall("`+", text)), default=0) + 1)
    return f"{fence}{language}\n{text.rstrip()}\n{fence}"


def page(version, pinned, rows, found, documented, stale):
    """The Markdown of the page `opa-latest`."""
    undocumented = [d for d in found if d.key not in documented]
    parts = [
        "# The latest release of OPA",
        "Each day, the workflow `opa-latest` tests rego4k against the latest release of OPA, if it is not the pinned "
        "version. The workflow writes this page. Do not change it by hand.",
        f"The pinned version (`opaVersion` in `gradle.properties`) was OPA {pinned} at the time of the last run. "
        "[The latest release of OPA](/verification/#the-latest-release-of-opa) describes the checks of the workflow.",
        "## The tested versions",
        "The record is [verification/opa-latest/tested-versions.tsv](verification/opa-latest/tested-versions.tsv). "
        "The date is the date of the last run that gave different results. Each column of a check gives the outcome of its step.",
        "| Version | Date | Baseline | Tests | Fuzz gate | Fuzz run | Differences | Not documented | Stale |\n"
        "|---|---|---|---|---|---|---|---|---|\n"
        + "\n".join("| " + " | ".join(row[column] for column in COLUMNS) + " |" for row in reversed(rows)),
        f"## The differences of OPA {version}",
        f"OPA {version} has {len(found)} differences from OPA {pinned}. Differences that are not documented: "
        f"{len(undocumented)}. Documented differences that do not occur: {len(stale)}. The workflow fails until each "
        "difference is fixed or documented, and each documented difference occurs.",
        "For each difference that is not documented, do these steps:\n"
        "1. Run the command of the difference, with `OPA_BIN` set to the opa binary of the release.\n"
        "2. Correct rego4k, so that the difference does not occur. Do not break the checks against the pinned version.\n"
        "3. If the difference must stay, add a line with its key and the reason to "
        "[verification/opa-latest/documented-differences.tsv](verification/opa-latest/documented-differences.tsv). "
        "If rego4k gives a different result from OPA on purpose, also add it to [Divergences from OPA](/divergences/).",
        "To get the opa binary of the release, run these commands. For a platform other than Linux on amd64, change `linux_amd64`.",
        block("sh", f"mkdir -p build/opa-{version} && cd build/opa-{version}\n"
                    f"curl -fLO https://github.com/open-policy-agent/opa/releases/download/{version}/opa_linux_amd64_static\n"
                    f"curl -fL https://github.com/open-policy-agent/opa/releases/download/{version}/opa_linux_amd64_static.sha256 | sha256sum -c\n"
                    "chmod +x opa_linux_amd64_static && export OPA_BIN=$PWD/opa_linux_amd64_static && cd -"),
    ]
    if not found:
        parts.append(f"No difference occurs with OPA {version}. You can update the pinned version. See "
                     "[Update the pinned version of OPA](/verification/#update-the-pinned-version-of-opa).")
    for d in found:
        status = f"Documented: {code(one_line(documented[d.key]))}" if d.key in documented else "**Not documented.**"
        parts += [f"### {code(d.key)}", f"{status} {d.what}"]
        if d.detail.strip():
            parts.append(block("text", "\n".join(d.detail.strip().splitlines()[:MAX_DETAIL_LINES])))
        if d.command:
            parts.append(block("sh", d.command))
    if stale:
        parts += ["## Documented differences that do not occur",
                  f"These keys are in `documented-differences.tsv`, but the difference does not occur with OPA {version}. "
                  "Remove their lines.",
                  "\n".join(f"- {code(key)}: {code(one_line(documented[key]))}" for key in stale)]
    parts += ["## The fuzz run",
              "The fuzz run (`fuzzNightly`) uses the date as its seed. Thus its differences have no stable key, and they do "
              "not fail the workflow. The job log gives their number. Examine them in the artifact `opa-latest` of the run. "
              f"A difference can also occur with OPA {pinned}."]
    return "\n\n".join(parts) + "\n"


def main(version, tests_outcome, gate_outcome, fuzz_outcome):
    pinned = pinned_version()
    outcomes = {"tests": tests_outcome, "fuzz-gate": gate_outcome, "fuzz": fuzz_outcome}
    found = builtin_differences(pinned) + conformance_differences(version, pinned) + test_differences(version) \
        + fuzz_gate_differences(version, pinned)
    found = step_differences(outcomes, found) + found
    documented = documented_differences()
    undocumented = [d.key for d in found if d.key not in documented]
    stale = sorted(documented.keys() - {d.key for d in found})
    today = datetime.datetime.now(datetime.timezone.utc).date().isoformat()
    rows = record(version, today, pinned, outcomes, found, undocumented, stale)
    PAGE.write_text(page(version, pinned, rows, found, documented, stale))
    fuzz_groups = len(list(FUZZ_REPORT.glob("findings/*.yaml"))) if FUZZ_REPORT.is_dir() else 0
    print(f"OPA {version}: {len(found)} differences, {len(undocumented)} not documented, {len(stale)} stale. See {PAGE}.")
    print(f"The fuzz run with the seed of the day found {fuzz_groups} groups of differences.")
    return 1 if undocumented or stale else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
