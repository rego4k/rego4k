# Design system

The design system is a folder in the site's repo, `design-system/`, inside the served folder so that pages can link it. It is the single source of truth for the site's look. Start it from `assets/design-system/`:

| File | Holds |
|---|---|
| `tokens.css` | Every colour (with its dark value), the font families, the type scale, spacing, radius and shadow, as custom properties on `:root`. |
| `fonts/` | The font files, when the fonts are self-hosted. |
| `assets/` | The logo, icons, images and any other brand file. Each file has one name that pages link, such as `assets/logo.svg`. |
| `components.html` | The specimen: every token and every component (buttons, cards, nav, forms, a section header), drawn only from `tokens.css`. |
| `DESIGN.md` | Where each value came from, the rules for using them, and a log of changes. |

A logo or icon loaded through `<img>` can't take the page's text colour, so it works on both backgrounds by itself: a `prefers-color-scheme` style inside the SVG, or a light and a dark file in a `<picture>`.

Pages use the tokens and never a raw value: a colour, a size or a font name in a page's CSS is a value that the next design system change misses.

## Get one

Ticket 01 asks the owner which of these it is.

- **Extract it** from the owner's live site or brand. Load the site with the Playwright MCP and read its computed styles: the most used text, background and accent colours, the font families and sizes of `h1` to `h3` and body text, the radius of buttons and cards, and the logo from the header (inline SVG, or the `src` of its image). For a repo, read its CSS custom properties, its Tailwind or theme config and its font imports. Map each value to a token, and record its source in `DESIGN.md`.
- **Adopt** an existing design system: a folder, a file of tokens, or a brand guide. Convert it to the files above, and keep its names in `DESIGN.md` beside the tokens.
- **Build it** from references. Ask for two or three sites or design systems that the owner likes, or suggest a short list from refero.styles that fits the niche. Choose a font with character from Fontshare or Fontjoy, because the default fonts mark a page as made by AI. Then run a round (see [rounds.md](rounds.md)) of two to four specimens, each a mix such as "fonts from A, colours from B".

Done when `components.html` shows every token in light and dark, the owner has approved it, and `DESIGN.md` names a source for every value.

## Change it

The owner can change the design system at any time after the site exists: a token, a font, the logo or another asset.

1. **Small change** (one value, one file the owner supplies): make it in `tokens.css` or `assets/`.
2. **A choice** ("try a warmer palette", "three logo directions"): run a round with no ticket, in `design-system/.rounds/<slug>/round-<R>/`. Add `design-system/.rounds/` to `.gitignore`. Each variation is the specimen with that variation's tokens or asset in place. Apply the pick.
3. **Show the effect:** take screenshots of `components.html` and of every page of the site, before and after, at 390 and 1440 wide, in light and dark. Show them to the owner side by side.
4. **Record** the change in `DESIGN.md`'s change log: the date, what changed, why, and the round that chose it.

Done when the owner has approved the after screenshots, every page passes the checks in [quality.md](quality.md#checks), and the log has the change.
