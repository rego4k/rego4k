package rego4k.server.shaking.pages

/**
 * The styles of the tree shaking page, after `sources.css` of the debugger, which has the colours, the explorer, the code
 * view, the marks of the deleted and the added lines, and the IDE layout. The rules style only the element of the page,
 * so a host keeps its own font and colours. The page fills the height of its box, and each column scrolls in its own box.
 */
const val STYLES = """
html, body { height: 100%; }
.shaking-signals { height: 100%; background: var(--bg); color: var(--text); font: 14px/1.4 var(--sans); }
#shaking { height: 100%; display: flex; flex-direction: column; box-sizing: border-box; }
#shaking > header { flex: 0 0 auto; display: flex; flex-wrap: wrap; gap: 8px 16px; align-items: center; padding: 8px 16px; border-bottom: 1px solid var(--border); }
#shaking h1 { font-size: 16px; margin: 0; }
#shaking h2 { font-size: 13px; margin: 0 0 6px; color: var(--muted); font-weight: 600; }
#shaking label { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; color: var(--muted); font-size: 13px; }
#shaking input, #shaking select, #shaking button { font: inherit; padding: 4px 8px; border: 1px solid var(--border); border-radius: var(--radius); background: var(--panel); color: var(--text); }
#shaking input { font-family: var(--mono); width: 280px; max-width: 100%; }
#shaking button { cursor: pointer; }
#shaking .entrypoint-field { display: inline-flex; width: 340px; max-width: 100%; border: 1px solid var(--border); border-radius: var(--radius); background: var(--panel); }
#shaking .entrypoint-field:focus-within { border-color: var(--accent); }
#shaking .entrypoint-field input { flex: 1 1 auto; min-width: 0; width: auto; border: 0; background: transparent; outline: none; }
#shaking .entrypoint-field button.shake { flex: 0 0 auto; margin: 2px; padding: 2px 10px; border-radius: var(--radius-control); }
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
  #shaking main { grid-template-columns: minmax(0, 1fr); grid-template-rows: auto minmax(0, 1fr) auto; }
}
"""
