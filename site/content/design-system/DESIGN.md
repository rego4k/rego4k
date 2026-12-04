# Design system: rego4k

A heavy display grotesk on cream paper, with deep green ink and amber for highlights. The page looks made by hand
and confident: solid blocks, a large radius and no decoration that moves.

## Sources

| Tokens | Source |
|---|---|
| Colour | The brief of round 1, v3: cream paper, a deep green accent, amber for highlights, a green-black dark mode. The hex values are new. Each text pair has a contrast of 4.5:1 or more in both themes (see the table below). |
| Type | `--font-display`: Cabinet Grotesk, weights 700 and 800, from Fontshare (`https://api.fontshare.com/v2/css?f[]=cabinet-grotesk@700,800`). `--font-body`: Satoshi, weights 400, 500 and 700, from Fontshare. `--font-mono`: JetBrains Mono, weights 400 and 600, self-hosted in `fonts/` (the files of Google Fonts, Latin and Latin Extended). The scale is the scale of the template, with larger `--text-xl`, `--text-2xl` and `--text-3xl` for the heavy headings. |
| Space and shape | The spacing scale of the template. The radii are larger than in the template (10, 16 and 28 px, and a pill for buttons). The layout tokens (`--column-min`, `--card-min`, `--fact-min`) set the width at which a grid stacks. |
| Logo and assets | The braces mark from `.scratch/logos/braces/` (the braces of a Rego rule body with an allow check inside). The geometry and the stroke width (2.6 in a 32 x 32 box) are the same. Only the colours changed. The wordmark uses Cabinet Grotesk 800. `assets/social-preview.png` (1280 x 640 px) is the image of a link preview (`og:image`) and the social preview of the GitHub repository: the mark, the wordmark and the headline of the home page in Cabinet Grotesk, with an amber band behind "hackable toolkit" as a `mark`. Java 2D draws it (see `.scratch/social-preview.md`). |

### Palette

| Token | Light | Dark | Use |
|---|---|---|---|
| `--color-bg` | `#f3ede0` | `#0e1913` | The page: cream paper, or green-black. |
| `--color-surface` | `#fbf8f0` | `#15241b` | Cards, the strip of facts, inputs. |
| `--color-text` | `#18241d` | `#ede6d4` | Body text and headings. 13.75:1 and 14.45:1 on `--color-bg`. |
| `--color-muted` | `#58604f` | `#a4ad9b` | Secondary text. 5.62:1 and 7.74:1 on `--color-bg`. |
| `--color-border` | `#d9cfb9` | `#2b3d31` | Lines and outlines. |
| `--color-accent` | `#1e5136` | `#86cfa0` | Links, the primary button, the braces of the mark, "4k" in the wordmark. |
| `--color-accent-text` | `#fbf8f0` | `#0e1913` | Text on `--color-accent`. 8.66:1 and 9.81:1. |
| `--color-accent-soft` | `#dde6d3` | `#1c3527` | Tags, the hover of the secondary button. |
| `--color-highlight` | `#efb841` | `#e8b03c` | The amber fill of `mark` and the rule of a note. |
| `--color-highlight-text` | `#18241d` | `#18170f` | Text on `--color-highlight`. 8.86:1 and 9.16:1. |
| `--color-highlight-ink` | `#9a6609` | `#f0bb4e` | The check of the mark. 4.21:1 and 10.22:1 on `--color-bg`. |
| `--color-block` | `#1e4a33` | `#1a3527` | The solid green block of a code example. |
| `--color-block-text` | `#f1ead8` | `#ede6d4` | Code on the block. 8.40:1 and 10.66:1. |
| `--color-block-muted` | `#a9c2ab` | `#9db7a3` | Comments and the file name on the block. 5.28:1 and 6.15:1. |
| `--color-code-keyword` | `#f2bf55` | `#f0bb4e` | Keywords on the block. 5.93:1 and 7.53:1. |
| `--color-code-string` | `#bfe0b4` | `#a9d9b4` | Strings on the block. 6.98:1 and 8.39:1. |
| `--color-block-line` | `#2b543d` | `#274031` | A line of code that the reader must find on the block, for example the current line of the debugger. Each colour of the block keeps 4.5:1 or more on it: `--color-block-text` 7.18:1 and 9.05:1, `--color-block-muted` 4.51:1 and 5.22:1, `--color-code-keyword` 5.07:1 and 6.40:1, `--color-code-string` 5.96:1 and 7.12:1. |
| `--color-code-error` | `#ffa79c` | `#ff9a8f` | An error in code on the block, and the breakpoint of a line. 5.41:1 and 6.49:1 on `--color-block`, 4.62:1 and 5.51:1 on `--color-block-line`. |
| `--color-code-inline` | `#d5e1c8` | `#253f2f` | The background of code in a line of text. Its green tint differs from the cream and the green-black of the page. `--color-text` 11.79:1 and 9.22:1, `--color-accent` 6.75:1 and 6.25:1, `--color-muted` 4.82:1 and 4.93:1 on it. |
| `--color-code-inline-border` | `#a9bd99` | `#3d5e48` | The hairline border of code in a line of text. |
| `--color-error` | `#b3261e` | `#ff8a80` | An error message. 5.60:1 and 7.88:1 on `--color-bg`, 6.16:1 and 7.08:1 on `--color-surface`. |

## Rules

- Use `--font-display` at `--weight-display` (800) for headings and for the numbers of the facts only. Use `--font-body` for all other text. Use `--font-mono` for code, module names and file names.
- The wordmark is one word, "rego4k", with "4k" in the accent. Keep "rego" and "4k" in one element (`<span class="wordmark">rego<span>4k</span></span>`): in a flex or grid container, two elements get a gap between them, and the word reads "rego 4k".
- Use `--color-accent` for the primary call to action, links and the mark. Put one primary button in the hero, and use a `.cta-link` in the other sections.
- A `mark` paints its amber as a band across the middle of each line (16% to 88% of the font's height), not as a solid background. The display type has a line height under 1, so a solid background of a `mark` that wraps would cover the line above it.
- Use amber sparingly. A page has at most one `mark`, and amber does not fill a button or a large area.
- Put a code example on `--color-block`, with a file name in the caption. Do not draw window controls.
- Show proof as measured facts on the ruled strip (`.facts`): a number in the display font and one sentence that says what was measured.
- Use the spacing tokens for each gap. The space between sections is `--space-16` or `--space-24`. The space inside a section is `--space-8` or less.
- Use `--radius-lg` for blocks and cards, `--radius-sm` for tags and inputs, `--radius-xs` for code in a line of text, and `--radius-pill` for buttons.
- Make a grid stack with `minmax(min(100%, var(--column-min)), 1fr)`. Then a page needs no media query for a narrow screen.
- Do not use these defaults of the niche: rows of icon cards with one-word titles, `// EYEBROW` labels above headings, logo strips, and motion for decoration.
- A chip (`.chip`) is a name in the mono font on `--color-accent-soft`, for example the name of an interface in a list of chips (`.chips`). The name of a module is a chip that links to the section of the module in the docs (`/docs/modules/#<artifact>`). The section links to the module on GitHub. A module name in a heading is a chip with the weight of the heading. A chip is never inside a block of code.
- Make a call to action in text a `.cta-link`: a bold link in `--color-accent` with an arrow before it (`→`, hidden from screen readers). Keep the buttons for the hero.
- An icon of the navigation is a Lucide icon (https://lucide.dev, ISC licence) with a stroke of 2 units in 24, in the colour of the text and hidden from screen readers. Only the GitHub mark has no text next to it.
- Put code in a line of text on `--color-code-inline`, with a border of `--color-code-inline-border`. A block of code stays on `--color-block`.
- Each page has a theme switch in the navigation: one button with a moon (light theme) or a sun (dark theme), in the web component `<theme-switch>` of the debugger (Rocket, the components of Datastar). Its `aria-pressed` is true when the page is dark. A click puts `data-theme` on `<html>` and stores the choice in `localStorage`. A small script in the `head` puts the stored choice on `<html>` before the first paint, or else the theme of `prefers-color-scheme`. It is the only script of the site outside a web component.
- Do not write JavaScript outside a web component of Rocket. The site serves `datastar.js` and `theme-switch.js` of the debugger at its root.
- `logo.svg` and `favicon.svg` change their colours with `prefers-color-scheme`. An `<img>` does not follow the `data-theme` switch of a page. Put the mark inline (as in the navigation of `components.html`) where it must follow the switch.
- Load Cabinet Grotesk and Satoshi from Fontshare's CSS, with a `preconnect` to `api.fontshare.com` and to
  `cdn.fontshare.com`. Do not put their files in the repository or in the built site: the ITF Free Font License
  forbids their distribution through a public repository. Load JetBrains Mono from `fonts/fonts.css`. Its licence (SIL
  OFL 1.1) is `fonts/jetbrains-mono-OFL.txt`, and it must stay next to the font files. A page loads nothing else from
  another host. The tests of the site (`site/content/`) check this.
- An SVG in an `<img>` cannot load a web font, so the wordmark in `logo.svg` is outlines of Cabinet Grotesk Extrabold (23 px, letter spacing -0.5), not text. To change the word, make the outlines again from the font, with the same size and spacing.

## Change log

- 2026-12-03: The first version, for round 1 of the design system (variation v3, "Workshop").
- 2026-12-03: The owner picked "Workshop" from four variations in round 1 (ticket "Which design system does the site
  use?"). The fonts still load from Fontshare and Google Fonts. Before the site goes live, put the font files in
  `fonts/` and load them from there, so that the site sends no request to another host.
- 2026-12-03: The wordmark in the navigation is one element, so that no gap splits "rego" from "4k".
- 2026-12-03: The fonts. This decision replaces the open item "self-host the fonts before launch". The owner decided
  that Cabinet Grotesk and Satoshi load from Fontshare, because the ITF Free Font License forbids their distribution
  through a public repository. JetBrains Mono is self-hosted in `fonts/` under the SIL OFL 1.1, with its licence next
  to the files. The link to Google Fonts is gone. The family names of `tokens.css` are the names of `fonts/fonts.css`
  and of Fontshare's CSS.
- 2026-12-03: Three colours for the debugger and the tree shaking page in the demo: `--color-block-line` (the
  current line on the block), `--color-code-error` (an error in code on the block) and `--color-error` (an error
  message). The demo maps the colours of the debugger to the tokens (`demo/src/main/kotlin/rego4k/demo/pages/demo.css`).
- 2026-12-03: The wordmark of `logo.svg` is outlines of Cabinet Grotesk Extrabold, so it looks the same where the font is not installed. The logo is 114 units wide, the width of the word.
- 2026-12-03: A `mark` is a band across the middle of each line, so that a highlight that wraps in the hero no longer overlaps itself.
- 2026-12-03: The braces of the mark are 1.5 units further from the tick, and the tick is 10% smaller, so the mark is more square and the tick has space. The mark is 26 units wide and 24 high.
- 2026-12-04: A theme switch in the navigation of each page. The owner asked for a switch between the light and the dark theme. The tokens already had the block `[data-theme="dark"]`.
- 2026-12-04: Code in a line of text has a background (`--color-code-inline`), a hairline border (`--color-code-inline-border`) and the radius `--radius-xs`. The owner said that code in a line of text was hard to see.
- 2026-12-04: The chip (`.chip`) replaces the tag (`.tag`). Each module name in the prose and under the paths of the home page is a chip that links to its section in the docs. The owner asked for module names as chips with links.
- 2026-12-04: The link with an arrow (`.cta-link`) replaces the ghost button (`.btn-ghost`) and the primary button under the paths of the home page. The owner said that one big button among links looked wrong.
- 2026-12-04: The navigation: "Features" and "Correctness" in place of "What it adds" and "Facts", and Docs after Correctness. Docs has a book icon and Demo a globe icon (Lucide, ISC licence). GitHub is the GitHub mark (Octicons) with no text, and the name "GitHub" for screen readers. The owner asked for these changes.
- 2026-12-04: The theme switch is the Rocket web component `<theme-switch>`, with Datastar. The owner decided that the site has no JavaScript outside a Rocket web component, except the small script in the `head` that sets the theme before the first paint.
- 2026-12-04: Each module name in the prose is a chip, also in a heading and in the text of another link. The owner asked that module names appear as chips in the same way everywhere, titles included.
