// The Rocket web component <theme-switch>: the choice of the theme of the page, `light`, `dark` or `system`. The theme
// is the attribute `data-theme` on <html>, which the tokens of the pages follow. The choice `system` follows
// `prefers-color-scheme`. `localStorage` keeps the choice with the key `rego4k-theme`. Before the first paint, the small
// script `first-paint.js` in the `head` sets `data-theme` from the same key.
//
// The server writes the buttons of the component. They use its local signals with Datastar attributes:
// - `$$choice`: the choice. A button sets it, for example `data-on:click="$$choice = 'dark'"`.
// - `$$dark`: true when the page has the dark theme, for example `data-attr:aria-pressed="String($$dark)"`.

import { rocket } from "./datastar.js";

const KEY = "rego4k-theme";
const root = document.documentElement;
const scheme = matchMedia("(prefers-color-scheme: dark)");
const systemTheme = () => (scheme.matches ? "dark" : "light");

/** The stored choice: `light`, `dark`, or `system` when the reader made no choice. */
function stored() {
    try {
        const choice = localStorage.getItem(KEY);
        return choice === "light" || choice === "dark" ? choice : "system";
    } catch (e) {
        return "system";
    }
}

/** Stores the [choice], or removes it for `system`. */
function store(choice) {
    try {
        if (choice === "system") localStorage.removeItem(KEY); else localStorage.setItem(KEY, choice);
    } catch (e) {
        // A browser with no storage keeps the choice for this page only.
    }
}

rocket("theme-switch", {
    mode: "light",
    setup({ $$, effect, cleanup }) {
        $$.choice = stored();
        // The theme of the page. Another script can set it too, for example a test, and the buttons follow it.
        $$.theme = root.dataset.theme;
        const watch = new MutationObserver(() => { $$.theme = root.dataset.theme; });
        watch.observe(root, { attributes: true, attributeFilter: ["data-theme"] });
        cleanup(() => watch.disconnect());
        $$.dark = () => $$.theme === "dark";
        effect(() => {
            const choice = $$.choice;
            store(choice);
            root.dataset.theme = choice === "system" ? systemTheme() : choice;
        });
        const follow = () => { if ($$.choice === "system") root.dataset.theme = systemTheme(); };
        scheme.addEventListener("change", follow);
        cleanup(() => scheme.removeEventListener("change", follow));
    },
});
