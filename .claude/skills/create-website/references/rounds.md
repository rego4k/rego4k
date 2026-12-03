# Rounds

A **round** puts two to four variations of one choice in front of the owner on a **board**, and records what the owner decides. A `prototype` ticket holds one or more rounds, and it is resolved when a round ends in a pick.

## Folder

Each round has its own folder: `.wayfinder/<site>/variants/<NN-ticket-slug>/round-<R>/`.

```text
round-1/
  index.html      the board, copied from assets/board.html
  v1.html         one file per variation
  v2.html
  v3.html
  ds/             a copy of the repo's design-system/ folder
```

The copy in `ds/` freezes the design system as it was for this round, so the round still opens the same way after the design system changes. Each variation links `ds/tokens.css` and takes its fonts and logo from `ds/`.

## 1. Make the variations

Make each variation answer the round's question in a different way. Two variations that differ only in colour or wording count as one. Name each one by its idea: "Proof first", "Product as hero", "Story in four steps".

- **Layout round:** the whole page, with real headings and short copy, and every section in place.
- **Copy round:** the chosen layout, with different headlines, offer statements and section copy.
- **Design system or asset round:** a copy of `ds/components.html` for each variation, with that variation's tokens or asset in place.

Build them in parallel subagents when there are three or more, one per variation. Give each subagent the brief, the round's question, its idea, the `ds/` path and this file.

Done when each variation opens without errors at 390 and 1440 wide (see [quality.md](quality.md#checks)), and no two share an idea.

## 2. Show the board

Copy `assets/board.html` to the round folder as `index.html`. Fill the JSON in its `<script id="round">` block: the ticket, the round number, the question and one entry for each variation with its `id`, `title` and one-line `idea`.

- **Inside Claude** (the Artifact tool is in this session): the Artifact host adds its own document skeleton, so publish a copy of `index.html` without one, made with `grep -v -x -E '<!doctype html>|<html lang="en">|<head>|</head>|<body>|</body>|</html>|<meta charset="utf-8">|<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">' index.html > board.html`. Publish `board.html` with `capabilities: {artifact: {}}`, and give each variation and each file in `ds/` through `files`, at the same relative paths. The owner marks variations and decides on the page, and the page saves the result as `picks.json`.
- **Elsewhere:** serve the round folder with `python3 -m http.server --directory <round folder>` and give the owner the URL. The owner decides on the page, then pastes the summary that its **Copy decision** button makes.

Done when the owner has the board's link or URL.

## 3. Read the decision

- **Inside Claude:** read it back with the Artifact tool: `action: "read"`, the board's `url` and `path: "picks.json"`.
- **Elsewhere:** take it from the owner's pasted summary.

A decision has one of three kinds:

- **Pick:** one variation wins. The ticket's round is over.
- **Mix:** parts of several variations, such as "hero from v1, sections from v3". Build the mix as one variation and show it in the next round, beside one or two variations that push it further.
- **Another round:** none is right. Make the next round from the owner's notes. Keep each variation that was marked `keep`, and drop each one marked `drop`.

Record each round under the ticket's `## Comments`: the question, each variation's title and idea, each mark and note, and the decision. Link the round folder and, inside Claude, the board's URL.

Done when the decision is recorded on the ticket. The ticket is resolved when a round ends in a pick. Its answer names the winning variation's file and the owner's reason.
