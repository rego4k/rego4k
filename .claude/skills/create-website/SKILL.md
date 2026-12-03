---
name: create-website
description: Websites and landing pages, charted as a wayfinder map and built through rounds of variations the owner picks from, on a design system kept in the site's repo. Use when the user wants a website, a landing page or a site redesign, when working the next ticket of a website map, and when changing a site's design system or one of its assets.
---

A site is built in its own repo by working a **map**: a wayfinder map at `.wayfinder/<site>/`, started from this skill's templates. Every choice the owner makes is a **round**: two to four variations on a **board**, from which the owner picks, mixes or asks for another round. The **design system** lives in the repo, and every page links it, so one token change reaches the whole site. Paths below are relative to this skill's folder.

Before any map work, read `~/.claude/skills/wayfinder/SKILL.md`. It owns the map mechanics: the map body, tickets, claims, fog of war and resolutions. This skill adds only what is specific to a website. The tracker is local markdown:

- **Map:** `.wayfinder/<site>/map.md`.
- **Ticket:** `.wayfinder/<site>/issues/NN-<slug>.md`, with `Type:`, `Status:` (`open`, `claimed` or `resolved`) and `Blocked by: NN, NN` lines under the title.
- **Frontier:** the open tickets whose blockers are all `resolved`; the lowest number goes first.
- **Claim:** set `Status: claimed` and save before any work.
- **Resolve:** add the answer under `## Answer`, set `Status: resolved`, and add one gist line with a link to the map's Decisions so far.

Pick the branch from what the owner asks for.

## Chart a site

1. **Place:** find the site's repo and the folder that is served (the repo root, `public/` or the framework's static folder). Ask the owner for a short `<site>` name. Add `.wayfinder/` to the repo's `.gitignore`.
2. **Map:** copy `assets/map.md` to `.wayfinder/<site>/map.md` and `assets/issues/` to `.wayfinder/<site>/issues/`. Fill the placeholders that you already know: the site's name, the repo and the served folder.
3. **Research:** start ticket 03 at once in a subagent. It needs only the niche, so ask the owner for the niche first if the request doesn't name it.
4. **Report:** list the frontier tickets by name, and stop. The next session works the first one.

Done when the map and its eight tickets read back from `.wayfinder/<site>/`, `.gitignore` holds `.wayfinder/`, and ticket 03 is claimed by its subagent.

## Work the next ticket

1. Load the map and take the ticket the owner named, or the first one on the frontier. Claim it.
2. Do what the ticket's body says. A `prototype` ticket is a round: follow [`references/rounds.md`](references/rounds.md).
3. Resolve it, then turn the fog it has cleared into new tickets, the way wayfinder does.

When the owner asks for the next ticket in the same session, take it. Otherwise stop after one HITL ticket, as wayfinder does.

Done when the ticket is `resolved`, its answer names the evidence (the pick, the file, the screenshot folder), and the map's Decisions so far has its line.

## Change the design system

This branch is for a site that already has `design-system/`. It needs no map. Follow [`references/design-system.md`](references/design-system.md#change-it).

Done when the owner has approved the new specimen and the site screenshots, and `DESIGN.md` records the change.

## Copy voice

The page copy takes its voice from the brief (ticket 02) and the niche research (ticket 03). For page copy, that voice replaces the Simplified Technical English rule. The audit in [`references/quality.md`](references/quality.md) lists the marks of machine-written copy.

## Images and video

Code makes shapes, icons, type, charts and simple 3D. A photo, a person, a real product or a video needs an image or video model. Use one when a connector in this session can generate media. When none can, put a placeholder of the final size and aspect into the page, and list each one with the prompt that would make it.
