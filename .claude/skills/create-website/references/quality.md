# Quality

## Audit

Go through every rule on every page, at 390 and 1440 wide, in light and dark. Fix each failure, and list the fixes on the ticket.

- **Hierarchy:** one `h1` per page. The hero says what the offer is, who it's for and what to do next, without a scroll at 1440 by 900. The main call to action is the strongest element on screen wherever it appears.
- **Spacing:** every gap comes from the spacing tokens. Space between sections is larger than space inside them. Text columns are 45 to 75 characters wide.
- **Type:** at most two families. Sizes come from the type scale. Body text is at least 16px on a phone. Headings break at natural phrase points.
- **Colour:** body text has a contrast of at least 4.5:1 and large text at least 3:1, in both themes. Every colour comes from a token.
- **Accessibility:** every image has `alt` text (empty for decoration). Every control can be reached and worked with the keyboard and shows its focus. Links say where they go. Motion stops when `prefers-reduced-motion` is set.
- **Copy:** every claim is concrete: a number, a name or an example. Headlines are plain statements in the brief's voice. Rewrite each of these marks of machine-written copy: "X, not Y" reframes, a question answered by a fragment ("Tired of X? Meet Y"), runs of three-word sentences, stock phrases ("unlock", "seamless", "elevate", "in today's fast-paced world"), and em dashes.
- **Proof:** testimonials, logos and numbers are real and come from the owner. Placeholders are marked as placeholders.

Done when every rule passes on every page, or the ticket names each exception and the reason for it.

## Checks

Serve the folder with `python3 -m http.server --directory <folder>`, and open each page with the Playwright MCP. At each width (390, 768, 1440) and in each colour scheme (`browser_emulate_media` with `colorScheme` light and dark):

1. Read the console. It has no errors.
2. Run this with `browser_evaluate`. It must return `[]`:
   ```js
   () => {
     const fails = [];
     if (document.documentElement.scrollWidth > innerWidth) fails.push('page scrolls sideways');
     document.querySelectorAll('body *').forEach(el => {
       const r = el.getBoundingClientRect();
       if (r.width && r.right > innerWidth + 1) fails.push(`overflows: ${el.tagName.toLowerCase()}.${el.className}`);
     });
     document.querySelectorAll('img').forEach(img => {
       if (!img.complete || !img.naturalWidth) fails.push(`broken image: ${img.src}`);
     });
     return fails.slice(0, 20);
   }
   ```
3. Take a full-page screenshot named `<page>-<width>-<scheme>.png` into `.wayfinder/<site>/shots/`, and look at it. The Playwright MCP saves files only inside the repo, so a site with no map uses another folder that `.gitignore` covers. Fix text over text, text that runs out of its box, and a section that is empty or crowded.

Done when every page returns `[]` at every width and scheme, and you have looked at every screenshot.
