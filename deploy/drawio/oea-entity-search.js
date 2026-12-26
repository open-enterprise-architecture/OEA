/*
 * SPDX-License-Identifier: AGPL-3.0-only
 * Copyright (c) OEA contributors
 *
 * OEA entity search for Draw.io labels (change us-077-drawio-entity-search, US-077, REQ-070).
 *
 * OEA's own plugin for the official, unmodified jgraph/drawio image: compose.yaml mounts this file read-only over the
 * file of the built-in demo plugin "rnd", and OEA loads it with the URL parameter p=rnd. It uses no Draw.io source.
 *
 * While a shape label is edited, typing "[[" opens a list of OEA entities under the label. The plugin only sends the
 * search text to the OEA window (window.parent) and shows the names and metatypes that come back; a selection replaces
 * "[[query" with the plain name and stores the mention of the entity (change us-180-drawio-label-names, design D2) in the
 * attribute "oeaMentions" of the shape, in the same undo step as the label, so that OEA shows the current name later.
 * Origin and window are checked strictly (design D4):
 *
 *   plugin -> OEA   {"event":"oea-entity-search-ready","protocol":1}
 *                   {"event":"oea-entity-search","seq":n,"q":"..."}
 *   OEA -> plugin   {"action":"oea-entity-results","seq":n,"items":[{"name":"...","metatype":"...","mention":"[[Name#entity:1]]"?}],"error":true?}
 *
 * Plain ES5, no dependencies. It relies on Draw.io internals (Draw.loadPlugin, the graph's cell editor and its
 * events); the smoke test of the repository (.github/workflows/drawio-plugin.yml) checks it on every image change.
 */
(function (root) {
	'use strict';

	var MAX_QUERY = 255;
	var MAX_ITEMS = 10;
	var MAX_TEXT = 255;
	var DEBOUNCE_MS = 150;
	var MAX_ENTITY_ID = 2147483647;
	var MENTIONS_ATTRIBUTE = 'oeaMentions';
	var UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';
	// The exact form of a mention of the text: [[Name#entity:<id>]] or [[Name#delta:<uuid>]], a name of 1 to 255 characters.
	var MENTION = new RegExp('^\\[\\[([^\\[\\]|\\n\\r]{1,' + MAX_TEXT + '})#(?:entity:([1-9][0-9]{0,9})|delta:(' + UUID + '))\\]\\]$');

	/** The mention as it is, or an empty string when the value is not a mention of the exact form (an ID from 1 to 2147483647). */
	function validMention(value) {
		if (typeof value !== 'string') {
			return '';
		}
		var match = MENTION.exec(value);
		if (!match || (match[2] !== undefined && Number(match[2]) > MAX_ENTITY_ID)) {
			return '';
		}
		return value;
	}

	/**
	 * The search text in front of the caret: the text between the last "[[" before the caret and the caret.
	 * Returns {start, query}, or null when there is no "[[", the text holds "]" or a line break, or it is
	 * longer than 255 characters.
	 */
	function detectQuery(text, caret) {
		if (typeof text !== 'string' || typeof caret !== 'number' || caret < 0 || caret > text.length) {
			return null;
		}
		var before = text.substring(0, caret);
		var open = before.lastIndexOf('[[');
		if (open < 0) {
			return null;
		}
		var query = before.substring(open + 2);
		if (query.length > MAX_QUERY || /[\]\r\n]/.test(query)) {
			return null;
		}
		return { start: open, query: query };
	}

	/** The origin of OEA from the "oeaOrigin" URL parameter: an http(s) origin without path, or null. */
	function parseOeaOrigin(search) {
		if (typeof search !== 'string') {
			return null;
		}
		var match = /[?&]oeaOrigin=([^&#]*)/.exec(search);
		if (!match) {
			return null;
		}
		var value;
		try {
			value = decodeURIComponent(match[1]);
		} catch (error) {
			return null;
		}
		return /^https?:\/\/[A-Za-z0-9.\-\[\]:]+$/.test(value) ? value : null;
	}

	/**
	 * The answer of OEA, or null when the message is not accepted: it must come from the OEA window and the OEA
	 * origin, be a JSON string with the action "oea-entity-results" and a numeric seq, and carry at most 10 items
	 * with a string name (at most 255 characters), an optional string metatype (at most 255 characters) and an optional
	 * mention; an item whose mention is not of the exact form is kept without one.
	 */
	function parseResults(event, oeaWindow, oeaOrigin) {
		if (!event || event.source !== oeaWindow || event.origin !== oeaOrigin || typeof event.data !== 'string') {
			return null;
		}
		var message;
		try {
			message = JSON.parse(event.data);
		} catch (error) {
			return null;
		}
		if (!message || message.action !== 'oea-entity-results' || typeof message.seq !== 'number'
				|| !isFinite(message.seq) || Object.prototype.toString.call(message.items) !== '[object Array]'
				|| message.items.length > MAX_ITEMS) {
			return null;
		}
		var items = [];
		for (var i = 0; i < message.items.length; i++) {
			var item = message.items[i];
			if (!item || typeof item.name !== 'string' || item.name.length === 0 || item.name.length > MAX_TEXT) {
				return null;
			}
			if (item.metatype !== undefined && item.metatype !== null
					&& (typeof item.metatype !== 'string' || item.metatype.length > MAX_TEXT)) {
				return null;
			}
			items.push({ name: item.name, metatype: (typeof item.metatype === 'string') ? item.metatype : '', mention: validMention(item.mention) });
		}
		return { seq: message.seq, items: items, error: message.error === true };
	}

	/** The channel to OEA: posts only to the given window with the target origin oeaOrigin, never "*". */
	function createChannel(oeaWindow, oeaOrigin) {
		return {
			post: function (message) {
				oeaWindow.postMessage(JSON.stringify(message), oeaOrigin);
			},
			parse: function (event) {
				return parseResults(event, oeaWindow, oeaOrigin);
			}
		};
	}

	/**
	 * Starts the plugin in a Draw.io editor, or returns null (inactive) without a valid oeaOrigin or a parent window.
	 * ui is the EditorUi of Draw.io, win the editor window.
	 */
	function start(ui, win) {
		var origin = parseOeaOrigin(win.location.search);
		var parent = win.parent;
		if (!origin || !parent || parent === win) {
			return null;
		}
		var channel = createChannel(parent, origin);
		var graph = ui.editor.graph;
		var doc = win.document;

		var textarea = null;
		var list = null;
		var items = [];
		var selected = 0;
		var seq = 0;
		var timer = null;
		var asked = null;
		var editing = false;
		var editingCell = null;
		// The mentions chosen in the label being edited, in the order of the choice.
		var chosen = [];

		function close() {
			if (timer !== null) {
				win.clearTimeout(timer);
				timer = null;
			}
			asked = null;
			items = [];
			if (list && list.parentNode) {
				list.parentNode.removeChild(list);
			}
			list = null;
		}

		function open() {
			return list !== null && items.length > 0;
		}

		/** The text node and offset of the caret and the search text in front of it, or null. */
		function current() {
			var selection = win.getSelection ? win.getSelection() : null;
			if (!editing || !textarea || !selection || selection.rangeCount === 0 || !selection.isCollapsed) {
				return null;
			}
			var node = selection.focusNode;
			if (!node || node.nodeType !== 3 || !textarea.contains(node)) {
				return null;
			}
			var found = detectQuery(node.data, selection.focusOffset);
			return found ? { node: node, start: found.start, caret: selection.focusOffset, query: found.query } : null;
		}

		function render() {
			if (!list) {
				list = doc.createElement('div');
				list.setAttribute('role', 'listbox');
				list.setAttribute('aria-label', 'OEA');
				var style = list.style;
				style.position = 'fixed';
				style.zIndex = '2147483000';
				style.background = '#ffffff';
				style.color = '#1f2937';
				style.border = '1px solid #9ca3af';
				style.borderRadius = '4px';
				style.boxShadow = '0 4px 12px rgba(0,0,0,0.25)';
				style.font = '13px sans-serif';
				style.minWidth = '220px';
				style.maxWidth = '420px';
				style.maxHeight = '280px';
				style.overflowY = 'auto';
				// A click on the list must not take the focus from the label: the editor ends the editing on blur.
				list.addEventListener('mousedown', function (event) {
					event.preventDefault();
				});
				doc.body.appendChild(list);
			}
			var rect = textarea.getBoundingClientRect();
			list.style.left = Math.max(0, rect.left) + 'px';
			list.style.top = (rect.bottom + 2) + 'px';
			while (list.firstChild) {
				list.removeChild(list.firstChild);
			}
			items.forEach(function (item, index) {
				var row = doc.createElement('div');
				row.setAttribute('role', 'option');
				row.setAttribute('aria-selected', index === selected ? 'true' : 'false');
				row.style.padding = '4px 8px';
				row.style.cursor = 'pointer';
				row.style.display = 'flex';
				row.style.gap = '12px';
				row.style.justifyContent = 'space-between';
				row.style.background = (index === selected) ? '#dbeafe' : 'transparent';
				var name = doc.createElement('span');
				name.textContent = item.name;
				row.appendChild(name);
				if (item.metatype) {
					var type = doc.createElement('span');
					type.style.color = '#6b7280';
					type.textContent = item.metatype;
					row.appendChild(type);
				}
				row.addEventListener('click', function () {
					choose(index);
				});
				list.appendChild(row);
			});
		}

		function choose(index) {
			var found = current();
			var item = items[index];
			close();
			if (!found || !item) {
				return;
			}
			var range = doc.createRange();
			range.setStart(found.node, found.start);
			range.setEnd(found.node, found.caret);
			var selection = win.getSelection();
			selection.removeAllRanges();
			selection.addRange(range);
			if (item.mention) {
				chosen.push(item.mention);
			}
			// The editor's own insertText path: the name is inserted as text, so an HTML label gets it escaped.
			if (!doc.execCommand || !doc.execCommand('insertText', false, item.name)) {
				found.node.data = found.node.data.substring(0, found.start) + item.name + found.node.data.substring(found.caret);
				range = doc.createRange();
				range.setStart(found.node, found.start + item.name.length);
				range.collapse(true);
				selection.removeAllRanges();
				selection.addRange(range);
			}
		}

		function ask(query) {
			if (query === asked) {
				return;
			}
			asked = query;
			if (timer !== null) {
				win.clearTimeout(timer);
			}
			timer = win.setTimeout(function () {
				timer = null;
				seq += 1;
				channel.post({ event: 'oea-entity-search', seq: seq, q: query });
			}, DEBOUNCE_MS);
		}

		function refresh() {
			var found = current();
			if (!found) {
				close();
				return;
			}
			ask(found.query);
		}

		function onResults(event) {
			var results = channel.parse(event);
			if (!results || results.seq !== seq || asked === null || !current()) {
				return;
			}
			if (results.error || results.items.length === 0) {
				items = [];
				if (list && list.parentNode) {
					list.parentNode.removeChild(list);
				}
				list = null;
				return;
			}
			items = results.items;
			selected = 0;
			render();
		}

		function onKeyDown(event) {
			if (!open()) {
				return;
			}
			var key = event.key;
			var consumed = true;
			if (key === 'ArrowDown') {
				selected = (selected + 1) % items.length;
				render();
			} else if (key === 'ArrowUp') {
				selected = (selected - 1 + items.length) % items.length;
				render();
			} else if (key === 'Enter' || key === 'Tab') {
				choose(selected);
			} else if (key === 'Escape') {
				close();
			} else {
				consumed = false;
			}
			if (consumed) {
				event.preventDefault();
				event.stopPropagation();
				if (event.stopImmediatePropagation) {
					event.stopImmediatePropagation();
				}
			}
		}

		function onKeyUp(event) {
			if (event.key === 'ArrowLeft' || event.key === 'ArrowRight' || event.key === 'Home' || event.key === 'End') {
				refresh();
			}
		}

		function attach() {
			var next = graph.cellEditor ? graph.cellEditor.textarea : null;
			if (!next || next === textarea) {
				return;
			}
			textarea = next;
			// Capture phase on the element itself: the keys are consumed before the editor's own handlers see them.
			textarea.addEventListener('keydown', onKeyDown, true);
			textarea.addEventListener('keyup', onKeyUp, false);
			textarea.addEventListener('input', refresh, false);
			textarea.addEventListener('blur', close, false);
		}

		/** Appends the mentions to "oeaMentions" of the shape: part of the transaction that is open, or a step of its own. */
		function store(cell, mentions) {
			if (!cell || mentions.length === 0 || typeof graph.setAttributeForCell !== 'function') {
				return;
			}
			var existing = typeof graph.getAttributeForCell === 'function' ? graph.getAttributeForCell(cell, MENTIONS_ATTRIBUTE) : null;
			graph.setAttributeForCell(cell, MENTIONS_ATTRIBUTE, (existing || '') + mentions.join(''));
		}

		// The attribute is neither in the tooltip nor in the description of the selection of the shape (a copy of the list:
		// the prototype of Draw.io stays as it is); "Edit Data" still shows it.
		if (graph.builtInProperties && typeof graph.builtInProperties.concat === 'function'
				&& graph.builtInProperties.indexOf(MENTIONS_ATTRIBUTE) < 0) {
			graph.builtInProperties = graph.builtInProperties.concat([MENTIONS_ATTRIBUTE]);
		}

		win.addEventListener('message', onResults, false);
		graph.addListener('editingStarted', function (sender, evt) {
			attach();
			editing = true;
			editingCell = evt && evt.getProperty ? evt.getProperty('cell') : null;
			chosen = [];
			close();
		});
		// Fires inside the model transaction of the label: the attribute is one undo step with the label.
		graph.addListener('labelChanged', function (sender, evt) {
			if (!editing || chosen.length === 0 || !evt || !evt.getProperty || evt.getProperty('cell') !== editingCell) {
				return;
			}
			var mentions = chosen;
			chosen = [];
			store(editingCell, mentions);
		});
		graph.addListener('editingStopped', function (sender, evt) {
			var cell = editingCell;
			var mentions = chosen;
			var cancelled = !!(evt && evt.getProperty && evt.getProperty('cancel'));
			editing = false;
			editingCell = null;
			chosen = [];
			close();
			// Mentions left here: the label did not change (the same name chosen again). A cancelled editing drops them.
			if (!cancelled) {
				store(cell, mentions);
			}
		});

		channel.post({ event: 'oea-entity-search-ready', protocol: 1 });
		return { channel: channel };
	}

	var api = {
		detectQuery: detectQuery,
		parseOeaOrigin: parseOeaOrigin,
		parseResults: parseResults,
		validMention: validMention,
		createChannel: createChannel,
		start: start,
		MAX_QUERY: MAX_QUERY,
		MAX_ITEMS: MAX_ITEMS,
		DEBOUNCE_MS: DEBOUNCE_MS
	};

	if (typeof module === 'object' && module && module.exports) {
		module.exports = api;
	}

	if (root && root.Draw && typeof root.Draw.loadPlugin === 'function') {
		root.Draw.loadPlugin(function (ui) {
			start(ui, root);
		});
	}
})(typeof window !== 'undefined' ? window : null);
