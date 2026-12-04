// The script of the theme of the demo, as on rego4k.dev (see ThemeChoice.kt). The `head` of each page loads it before
// the first paint, as a file, because the Content-Security-Policy of the demo allows no inline script.
(function () {
  var root = document.documentElement, key = "rego4k-theme";
  try { var stored = localStorage.getItem(key); if (stored === "light" || stored === "dark") root.dataset.theme = stored; } catch (e) {}
  function show() {
    var chosen = root.dataset.theme || "system";
    document.querySelectorAll("[data-theme-choice]").forEach(function (button) { button.setAttribute("aria-pressed", String(button.dataset.themeChoice === chosen)); });
  }
  document.addEventListener("DOMContentLoaded", show);
  // Another script can set the theme too, for example a test. The buttons follow the attribute.
  new MutationObserver(show).observe(root, { attributes: true, attributeFilter: ["data-theme"] });
  document.addEventListener("click", function (event) {
    var button = event.target.closest("[data-theme-choice]");
    if (!button) return;
    var theme = button.dataset.themeChoice;
    if (theme === "system") delete root.dataset.theme; else root.dataset.theme = theme;
    try { if (theme === "system") localStorage.removeItem(key); else localStorage.setItem(key, theme); } catch (e) {}
    show();
  });
})();
