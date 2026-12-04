// The Rocket web component <scroll-into-view>: an empty, hidden element in the element that must be in view, for
// example the current line of the code view (see `scrollIntoView` in components/Datastar.kt). When the server puts it in the page,
// the component scrolls the nearest box around its parent that can scroll, so that the parent is in view. It does not
// scroll the page or the other boxes around it, as `Element.scrollIntoView` does, so the toolbar of the page stays in view.

import { rocket } from "./datastar.js";

/** Scrolls the nearest box around the [element] that scrolls vertically, so that the element is in the middle of it. */
function scrollItsBox(element) {
    for (let box = element.parentElement; box; box = box.parentElement) {
        const style = getComputedStyle(box);
        if (!/(auto|scroll)/.test(style.overflowY) || box.scrollHeight <= box.clientHeight) continue;
        const r = element.getBoundingClientRect(), b = box.getBoundingClientRect();
        if (r.top < b.top || r.bottom > b.bottom) box.scrollTop += r.top - b.top - (b.height - r.height) / 2;
        return;
    }
}

rocket("scroll-into-view", {
    mode: "light",
    setup({ host }) {
        // The server patches the page in one pass. The next frame has the layout of the whole patch.
        requestAnimationFrame(() => { if (host.parentElement) scrollItsBox(host.parentElement); });
    },
});
