package rego4k.server.shaking.pages

/**
 * The styles of the tree shaking page, after `sources.css` of the debugger, which has the colours, the explorer, the code
 * view, the marks of the deleted and the added lines, and the IDE layout. The rules style only the element of the page,
 * so a host keeps its own font and colours. In a wide window, the
 * page fills the height of its box, and each column scrolls in its own box. In a narrow window, the page scrolls.
 */
const val STYLES = """
@media (min-width: 901px) {
  html, body, .shaking-signals, #shaking { height: 100%; }
}
.shaking-signals { background: var(--bg); color: var(--text); font: 14px/1.4 var(--sans); }
#shaking { display: flex; flex-direction: column; box-sizing: border-box; }
#shaking > header { flex: 0 0 auto; display: flex; flex-wrap: wrap; gap: 8px 16px; align-items: center; padding: 8px 16px; border-bottom: 1px solid var(--border); }
#shaking h1 { font-size: 16px; margin: 0; }
#shaking h2 { font-size: 13px; margin: 0 0 6px; color: var(--muted); font-weight: 600; }
#shaking label { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; color: var(--muted); font-size: 13px; }
#shaking input, #shaking select, #shaking button { font: inherit; padding: 4px 8px; border: 1px solid var(--border); border-radius: var(--radius); background: var(--panel); color: var(--text); }
#shaking input { font-family: var(--mono); width: 280px; max-width: 100%; }
#shaking button { cursor: pointer; }
#shaking .entrypoints { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; flex: 1 1 420px; min-width: 0; max-width: 720px; }
#shaking .entrypoint-field { display: flex; flex-wrap: wrap; align-items: center; gap: 4px; flex: 1 1 auto; min-width: 0; padding: 2px; border: 1px solid var(--border); border-radius: var(--radius); background: var(--panel); }
#shaking .entrypoint-field:focus-within { border-color: var(--accent); }
#shaking .entrypoint-field input { flex: 1 1 120px; min-width: 0; width: auto; border: 0; background: transparent; outline: none; }
#shaking .entrypoint-field button.add, #shaking .entrypoint-field button.shake { flex: 0 0 auto; padding: 2px 10px; border-radius: var(--radius-control); }
#shaking .entrypoint-field button.add { font-family: var(--mono); }
#shaking button:disabled { opacity: 0.5; cursor: not-allowed; }
#shaking .chips { display: contents; list-style: none; }
#shaking .chip { display: inline-flex; align-items: center; gap: 2px; max-width: 100%; padding: 0 2px 0 8px; border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg); color: var(--text); font-family: var(--mono); font-size: 12px; overflow-wrap: anywhere; }
#shaking .chip button.remove { padding: 0 6px; border: 0; background: transparent; color: var(--muted); line-height: 1.4; }
#shaking .chip button.remove:hover { color: var(--error); }
#shaking .status a { color: var(--accent); }
#shaking .kept-rules { margin: 0; padding: 0; list-style: none; font-size: 12px; }
#shaking .kept-rules li { padding: 4px 0; border-top: 1px solid var(--border); }
#shaking .kept-rules li:first-child { border-top: 0; }
#shaking .kept-rules .rule { display: flex; gap: 8px; font-family: var(--mono); }
#shaking .kept-rules .rows { flex: 0 0 auto; color: var(--muted); }
#shaking .kept-rules .head { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
#shaking .kept-rules .reached-by { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 2px; }
#shaking .kept-rules .chip { padding: 0 8px; font-size: 11px; }
#shaking .note { color: var(--muted); font-size: 12px; }
#shaking button.shake, #shaking .views button.chosen { background: var(--accent); color: var(--accent-text); border-color: var(--accent); }
#shaking .views { display: flex; gap: 4px; }
#shaking .status { flex: 0 0 auto; padding: 6px 16px; font-family: var(--mono); font-size: 12px; border-bottom: 1px solid var(--border); white-space: pre-wrap; }
#shaking .status.error { color: var(--error); }
#shaking main { flex: 1 1 auto; grid-template-columns: 200px minmax(0, 2fr) minmax(0, 1fr); }
#shaking .explorer { max-height: 100%; box-sizing: border-box; }
#shaking .file-title { font-family: var(--mono); font-size: 12px; color: var(--muted); margin-bottom: 6px; }
#shaking .removed-file { color: var(--muted); padding: 12px; }
#shaking .line.deleted .text, #shaking .line.deleted .text span { text-decoration: none; }
#shaking .files .removed { text-decoration: line-through var(--error) 2px; }
#shaking .panel { background: var(--panel); border: 1px solid var(--border); border-radius: var(--radius); padding: 8px 10px; margin-bottom: 12px; }
#shaking .counts td { padding: 2px 12px 2px 0; }
#shaking .counts td.number { text-align: right; font-family: var(--mono); }
#shaking .builtins { margin: 0; padding-left: 18px; font-family: var(--mono); font-size: 12px; }
#shaking .legend { max-height: none; margin-bottom: 6px; }
#shaking .legend .line { white-space: normal; }
#shaking .panel .files li { cursor: default; }
@media (max-width: 900px) {
  #shaking .explorer, #shaking .code { max-height: none; }
  /* The page scrolls to the dry run, with the status line above it. */
  #shaking main { scroll-margin-top: 96px; }
}
/* A finger needs about 44px. */
@media (pointer: coarse), (max-width: 900px) {
  #shaking button, #shaking select, #shaking input { min-height: 44px; }
  #shaking .chip button.remove { min-width: 44px; }
}
"""
