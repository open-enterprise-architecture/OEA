# Tasks

## 1. Labels and mentions

- [x] 1.1 `state/drawio/labelNames.ts` (D1, D3): read and write `oeaMentions`, find the occurrence of a mention. Tests (`it.each`): text and HTML label; name of 1, 255 characters (found) and 256 (no mention); names with `&`, `<`, `[x]`, no-break space; letter or digit before and after the name; two entities, the same one twice, "ERP" and "ERP Cloud"; name split by formatting; invalid attribute, ID 2147483647 and 2147483648; `oeaMentions` on a plain `mxCell` ignored; `object` and `UserObject`; XML without `oeaMentions` returned unchanged as the same string
- [x] 1.2 `collectMentionKeys` with escaped names (D1): a name of 255 characters with `&`, `<` and `"` in `oeaMentions` found, 256 not found; existing tests unchanged

## 2. Preview

- [x] 2.1 `DrawioBlock` and `MarkdownView` pass on the current names (D4): resolved, pending, failed, deleted and restored, text for screen readers in English and German; label without `html=1` escaped as a whole (`<b>A & B</b>` shown as typed); contrast of the colors of a deleted name computed in a test (at least 4.5:1 on white); posted again when the names arrive; read view, preview of the editor, former version, solution, portal
- [x] 2.2 Viewer shows the label of `object` and `UserObject`, sanitized (stories with the payloads of REQ-180 as `label` too)

## 3. Editor and plugin

- [x] 3.1 `DrawioEditorModal` (D5): current names on loading (a label without `html=1` not HTML-escaped), mentions without their name removed on saving, limit of the chapter checked on that XML (100 000 accepted, 100 001 refused). Tests: cancel, by hand, text around, deleted entity unmarked and kept, setting off
- [x] 3.2 Bridge and plugin (D2): `mention` of an item, with a name of 1 and 255 characters and IDs 1 and 2147483647 accepted; an empty name, 256 characters, ID 0 or 2147483648, a foreign form or a missing `mention` taken as plain name, the item kept; appended in `labelChanged`, same name chosen again, Escape (applied) and Shift+Escape (cancelled), "Save & Exit" while a label is edited, two choices in one label, `oeaMentions` not in the tooltip (`builtInProperties` of the graph only). Unit tests of the plugin and `frontend/scripts/drawio-plugin-smoke.mjs` against the pinned image (D7)

## 4. Go-live, stories and documentation

- [x] 4.1 Test of the go-live: `#delta:` in `oeaMentions` of a `drawio` block becomes `#entity:`, a delta without an entity stays (D6)
- [x] 4.2 Stories of SCR-069 with a renamed and a deleted entity in a Draw.io label, axe without violations; stories of SCR-073 with a fixed point in time: two renderings at different times give the same image
- [x] 4.3 REQ-070 (AC11 renamed entity in the preview, AC12 deleted entity, AC13 editor and name edited by hand, AC14 solution, go-live and portal; Draw.io context, change history), REQ-078 (entity mention in the editor), `business-objects/document-collection.md` (table, BR-09), US-077 (Out of Scope), US-180, SCREENS.md, sprint plan, manual in English and German (`usage/entity-documentation`, `administration/diagram-rendering`), traceability
- [x] 4.4 All gates of "Before Pushing"
