#!/usr/bin/env python3
"""
Finds the bug reports and the security advisories of OPA that nobody has triaged for rego4k, and writes them to
`verification/opa-issues/untriaged.md`. See the README in this directory. Run it from the root of the repository:

    python3 -I verification/opa-issues/issues.py              # the page, and the text of each issue for an agent
    python3 -I verification/opa-issues/issues.py --page-only  # only the page: about 12 requests (the nightly job)

A bug report is an issue of open-policy-agent/opa with the type Bug (issue types started in 2024) or the label `bug`.
The script reads a GitHub token from $GITHUB_TOKEN or `.scratch/github-token`, and never prints it.

The script writes the text of the issues to `build/opa-issues/` (not committed):
- `index.tsv`: one line for each issue: number, triage status, state, labels, number of comments, title.
- `batches/NNNNN-NNNNN.txt`: 100 untriaged issues for each file, with the title, state, labels, body and comments,
  without HTML comments, the headings of the issue template, images, bots and the middle of long logs.
- `advisories.txt`: the security advisories, with their CVE, severity, affected versions and description.
The comments of an issue are kept in `build/opa-issues/raw/` with the time of the last change of the issue, so a
second run fetches only the comments of new or changed issues.
"""
import argparse
import html
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

REPO = "open-policy-agent/opa"
QUERIES = ["is:issue type:Bug", "is:issue label:bug"]
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(ROOT, "build", "opa-issues")
TRIAGED = os.path.join(HERE, "triaged.tsv")
PAGE = os.path.join(HERE, "untriaged.md")
STATUSES = {"fixed", "tested", "irrelevant"}
BATCH = 100
BODY_LIMIT = 3000
COMMENT_LIMIT = 1200
COMMENTS_PER_ISSUE = 8


def token():
    if os.environ.get("GITHUB_TOKEN"):
        return os.environ["GITHUB_TOKEN"]
    path = os.path.join(ROOT, ".scratch", "github-token")
    return open(path).read().strip() if os.path.exists(path) else ""


def get(url, auth):
    """Gets one page of JSON, and if the page has a next page. If the rate limit is used up, it waits for the reset.
    After a network fault or a server error, it tries again up to 5 times."""
    failures = 0
    while True:
        request = urllib.request.Request(url, headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": "rego4k-opa-issues",
            **({"Authorization": f"Bearer {auth}"} if auth else {}),
        })
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                body = json.load(response)
                more = 'rel="next"' in response.headers.get("Link", "")
                if int(response.headers.get("X-RateLimit-Remaining", "1")) == 0:
                    wait = max(0, int(response.headers.get("X-RateLimit-Reset", "0")) - int(time.time())) + 5
                    print(f"The rate limit is used up: waiting {wait} s", file=sys.stderr)
                    time.sleep(wait)
                return body, more
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                wait = max(60, int(e.headers.get("X-RateLimit-Reset", "0")) - int(time.time()) + 5)
            elif e.code >= 500 and failures < 5:
                failures += 1
                wait = 10 * failures
            else:
                raise
            print(f"HTTP {e.code}: waiting {wait} s", file=sys.stderr)
            time.sleep(wait)
        except (urllib.error.URLError, TimeoutError) as e:
            # A network fault: try again a few times, then stop.
            if failures >= 5:
                raise
            failures += 1
            print(f"{e}: waiting {10 * failures} s", file=sys.stderr)
            time.sleep(10 * failures)


def search(query, auth):
    """All the issues of [query]. The search API gives at most 1000 results for a query, and 30 requests a minute."""
    q = urllib.parse.quote(f"repo:{REPO} {query}")
    page, items = 1, []
    while True:
        body, more = get(f"https://api.github.com/search/issues?q={q}&sort=created&order=asc&per_page=100&page={page}", auth)
        items += body["items"]
        if body.get("incomplete_results"):
            print(f"GitHub gave incomplete results for '{query}'. Run the script again.", file=sys.stderr)
        if not more:
            return items
        page += 1
        time.sleep(2)


def advisories(auth):
    page, items = 1, []
    while True:
        body, more = get(f"https://api.github.com/repos/{REPO}/security-advisories?state=published&per_page=100&page={page}", auth)
        items += body
        if not more:
            return items
        page += 1


def comments(issue, auth):
    """The comments of [issue] that a person wrote. The cache is valid while the issue does not change."""
    n = issue["number"]
    if issue["comments"] == 0:
        return []
    path = os.path.join(OUT, "raw", f"{n}.json")
    if os.path.exists(path):
        cached = json.load(open(path))
        if cached["updated_at"] == issue["updated_at"]:
            return cached["comments"]
    items, _ = get(f"https://api.github.com/repos/{REPO}/issues/{n}/comments?per_page=100", auth)
    people = [{"user": c["user"]["login"], "body": c.get("body") or ""} for c in items if not is_bot(c.get("user"))]
    json.dump({"updated_at": issue["updated_at"], "comments": people}, open(path, "w"))
    return people


def is_bot(user):
    return user is None or user.get("type") == "Bot" or user.get("login", "").endswith("[bot]")


TEMPLATE = re.compile(
    r"^(#+\s*)?(Short description|Steps To Reproduce|Expected behavior|Actual Behavior|Additional context|"
    r"What is the underlying problem.*|What else do we need to know\?|Describe the bug|To Reproduce|"
    r"Steps to Reproduce the Problem|Expected Behavior)\s*:?\s*$",
    re.IGNORECASE | re.MULTILINE,
)


def clean(text, limit):
    """Removes the text that costs tokens and says little: HTML comments, template headings, images, the middle of
    long code blocks (logs and stack traces), and runs of blank lines."""
    if not text:
        return ""
    text = re.sub(r"<!--.*?-->", "", text, flags=re.DOTALL)
    text = re.sub(r"!\[[^\]]*\]\([^)]*\)", "[image]", text)
    text = re.sub(r"<img[^>]*>", "[image]", text)
    text = re.sub(r"</?(details|summary|p|br|sub|sup)[^>]*>", "", text)
    text = TEMPLATE.sub("", text)
    text = html.unescape(text)

    def shorten(match):
        lines = match.group(0).split("\n")
        if len(lines) <= 40:
            return match.group(0)
        return "\n".join(lines[:25] + [f"[... {len(lines) - 35} lines]"] + lines[-10:])

    text = re.sub(r"```.*?```", shorten, text, flags=re.DOTALL)
    text = re.sub(r"[ \t]+\n", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text).strip()
    return text if len(text) <= limit else text[:limit] + f" [... {len(text) - limit} chars]"


def read_triaged():
    """The triaged ids (an issue number or a GHSA id) and their status. A wrong line stops the script."""
    triaged = {}
    for k, line in enumerate(open(TRIAGED), 1):
        if not line.strip() or line.startswith("#"):
            continue
        fields = line.rstrip("\n").split("\t")
        if len(fields) != 3 or fields[1] not in STATUSES or not fields[2].strip():
            sys.exit(f"{TRIAGED}:{k}: a line is <id> TAB <{'|'.join(sorted(STATUSES))}> TAB <note>")
        triaged[fields[0]] = fields[1]
    return triaged


def labels(issue):
    return ", ".join(sorted(l["name"] for l in issue["labels"]))


def write_page(issues, ghsas, triaged):
    open_bugs = [i for i in issues if str(i["number"]) not in triaged]
    open_ghsas = [a for a in ghsas if a["ghsa_id"] not in triaged]
    known = {str(i["number"]) for i in issues} | {a["ghsa_id"] for a in ghsas}
    unknown = sorted(set(triaged) - known)
    lines = [
        "# The untriaged bug reports of OPA",
        "",
        "`verification/opa-issues/issues.py` writes this page. Do not change it by hand. See",
        "[the README](README.md) for how to triage an issue.",
        "",
        f"- **Bug reports:** {len(issues)}, of which **{len(open_bugs)} are not triaged**.",
        f"- **Security advisories:** {len(ghsas)}, of which **{len(open_ghsas)} are not triaged**.",
        "",
    ]
    if unknown:
        lines += ["## Triaged ids that are not bug reports now", "",
                  "OPA removed the type or the label, or the id is wrong. Examine each one.", ""]
        lines += [f"- `{u}`" for u in unknown] + [""]
    lines += ["## Security advisories", ""]
    lines += [f"- [{a['ghsa_id']}]({a['html_url']}) {a.get('summary', '').strip()} "
              f"({a.get('severity')}, {(a.get('published_at') or '')[:10]})" for a in open_ghsas] or ["None."]
    lines += ["", "## Bug reports", ""]
    for i in sorted(open_bugs, key=lambda i: i["number"], reverse=True):
        title = i["title"].replace("[", "\\[").replace("]", "\\]").strip()
        detail = i["state"] + (f"; {labels(i)}" if labels(i) else "")
        lines.append(f"- [#{i['number']}]({i['html_url']}) {title} ({detail})")
    if not open_bugs:
        lines.append("None.")
    open(PAGE, "w").write("\n".join(lines) + "\n")
    return len(open_bugs), len(open_ghsas), len(unknown)


def write_corpus(issues, ghsas, triaged, auth):
    os.makedirs(os.path.join(OUT, "raw"), exist_ok=True)
    with open(os.path.join(OUT, "index.tsv"), "w") as index:
        index.write("number\ttriage\tstate\tlabels\tcomments\ttitle\n")
        for i in issues:
            title = i["title"].replace("\t", " ").replace("\n", " ")
            index.write(f"{i['number']}\t{triaged.get(str(i['number']), '-')}\t{i['state']}\t{labels(i)}\t{i['comments']}\t{title}\n")

    with open(os.path.join(OUT, "advisories.txt"), "w") as f:
        for a in ghsas:
            affected = "; ".join(f"{(v.get('package') or {}).get('name')} {v.get('vulnerable_version_range')} "
                                 f"(fixed {v.get('patched_versions')})" for v in a.get("vulnerabilities") or [])
            f.write(f"=== {a['ghsa_id']} [{a.get('cve_id') or '-'}] [{a.get('severity')}] "
                    f"[{triaged.get(a['ghsa_id'], 'untriaged')}] {a.get('summary')}\n")
            f.write(f"published {(a.get('published_at') or '')[:10]}; affected: {affected or '-'}\n")
            f.write(clean(a.get("description"), BODY_LIMIT * 2) + "\n\n")

    batches = os.path.join(OUT, "batches")
    os.makedirs(batches, exist_ok=True)
    for old in os.listdir(batches):
        os.remove(os.path.join(batches, old))
    todo = [i for i in issues if str(i["number"]) not in triaged]
    for start in range(0, len(todo), BATCH):
        chunk = todo[start:start + BATCH]
        with open(os.path.join(batches, f"{chunk[0]['number']:05d}-{chunk[-1]['number']:05d}.txt"), "w") as f:
            for i in chunk:
                state = i["state"] + (f" ({i['state_reason']})" if i.get("state_reason") else "")
                f.write(f"=== #{i['number']} [{state}] [{labels(i) or '-'}] {i['title']}\n")
                body = clean(i.get("body"), BODY_LIMIT)
                if body:
                    f.write(body + "\n")
                notes = comments(i, auth)
                for c in notes[:COMMENTS_PER_ISSUE]:
                    text = clean(c["body"], COMMENT_LIMIT)
                    if text:
                        f.write(f"--- {c['user']}:\n{text}\n")
                if len(notes) > COMMENTS_PER_ISSUE:
                    f.write(f"--- [{len(notes) - COMMENTS_PER_ISSUE} more comments]\n")
                f.write("\n")
    size = sum(os.path.getsize(os.path.join(batches, n)) for n in os.listdir(batches))
    print(f"{len(todo)} untriaged issues in {len(os.listdir(batches))} batch files in {batches}: "
          f"{size // 1024} KB, about {size // 4000}k tokens", file=sys.stderr)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--page-only", action="store_true", help="write only untriaged.md, without the comments")
    args = parser.parse_args()
    auth = token()
    if not auth:
        print("No token: GitHub permits 60 requests an hour without one, which is too few.", file=sys.stderr)

    triaged = read_triaged()
    found = {}
    for query in QUERIES:
        for item in search(query, auth):
            found[item["number"]] = item
    issues = [found[n] for n in sorted(found)]
    ghsas = sorted(advisories(auth), key=lambda a: a.get("published_at") or "")

    bugs, ghsa, unknown = write_page(issues, ghsas, triaged)
    print(f"{len(issues)} bug reports and {len(ghsas)} advisories: {bugs} bug reports and {ghsa} advisories "
          f"not triaged, {unknown} triaged ids not found. See {os.path.relpath(PAGE, ROOT)}.", file=sys.stderr)
    if not args.page_only:
        write_corpus(issues, ghsas, triaged, auth)


if __name__ == "__main__":
    main()
