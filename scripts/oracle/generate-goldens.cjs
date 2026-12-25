#!/usr/bin/env node
// Dev-time oracle script for the golden corpus (NOT part of the build, D3:
// Asciidoctor is a dev-time oracle only; the Java tests run offline against
// the committed golden files).
//
// Usage:  cd scripts/oracle && npm install   (needs Node >= 20, tested with v22)
//         node generate-goldens.cjs
// Writes tests/com.vogella.asciidoc.lsp.server.tests/oracle/golden/<key>.json
// for every *.adoc in oracle/doctest/ (key = doctest-<name>) and fixtures/
// (key = fixture-<name>, include-part.adoc skipped).
//
// Design + frozen walker rules: peon-plan/active-plan.md §23/§23b/§23c.
'use strict';
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..', '..');
const TESTS = path.join(ROOT, 'tests', 'com.vogella.asciidoc.lsp.server.tests');
const OUT = path.join(TESTS, 'oracle', 'golden');

const CORPUS = [
  { dir: path.join(TESTS, 'oracle', 'doctest'), prefix: 'doctest-' },
  { dir: path.join(TESTS, 'fixtures'), prefix: 'fixture-' },
];
const SKIP = new Set(['include-part.adoc']);

// ---------- HTML token scanning (frozen regex scanner, §23c) ----------

const VOID = new Set(['img', 'hr', 'br', 'col', 'area', 'base', 'embed', 'source',
  'track', 'wbr', 'input', 'link', 'meta', 'param']);

const TAG_RE = /<!--[\s\S]*?-->|<\/([a-zA-Z][a-zA-Z0-9]*)>|<([a-zA-Z][a-zA-Z0-9]*)((?:\s+[^\s"'>\/=]+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s"'>]+))?)*)\s*(\/?)>/g;
const ATTR_RE = /([^\s"'>\/=]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+)))?/g;

function parseAttrs(s) {
  const attrs = {};
  ATTR_RE.lastIndex = 0;
  let m;
  while ((m = ATTR_RE.exec(s)) !== null) {
    const key = m[1].toLowerCase();
    const val = m[2] !== undefined ? m[2] : m[3] !== undefined ? m[3] : m[4] !== undefined ? m[4] : '';
    attrs[key] = val;
  }
  return attrs;
}

function parseTokens(html) {
  const tokens = [];
  let last = 0;
  TAG_RE.lastIndex = 0;
  let m;
  while ((m = TAG_RE.exec(html)) !== null) {
    if (m.index > last) tokens.push({ t: 'text', v: html.slice(last, m.index) });
    if (m[0].startsWith('<!--')) { /* comment: skip */ }
    else if (m[1]) tokens.push({ t: 'close', tag: m[1].toLowerCase() });
    else tokens.push({ t: 'open', tag: m[2].toLowerCase(), attrs: parseAttrs(m[3] || ''), void: !!m[4] || VOID.has(m[2].toLowerCase()) });
    last = TAG_RE.lastIndex;
  }
  if (last < html.length) tokens.push({ t: 'text', v: html.slice(last) });
  return tokens;
}

// Returns [childrenTokens, nextIndex] — depth counting over same-name open/close.
function collectChildren(tokens, i, tag) {
  const kids = [];
  let depth = 0;
  for (; i < tokens.length; i++) {
    const tk = tokens[i];
    if (tk.t === 'open' && tk.tag === tag && !tk.void) { depth++; if (depth === 1) continue; kids.push(tk); }
    else if (tk.t === 'close' && tk.tag === tag) { depth--; if (depth === 0) return [kids, i + 1]; kids.push(tk); }
    else if (depth > 0) kids.push(tk);
  }
  return [kids, i];
}

const NAMED_ENTITIES = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: '\u00a0',
  rsquo: '\u2019', lsquo: '\u2018', rdquo: '\u201d', ldquo: '\u201c', hellip: '\u2026',
  mdash: '\u2014', ndash: '\u2013', rsaquo: '\u203a', laquo: '\u2039', times: '\u00d7',
  deg: '\u00b0', middot: '\u00b7', bull: '\u2022', deg: '\u00b0', copy: '\u00a9', reg: '\u00ae', trade: '\u2122' };

function decodeEntities(s) {
  return s.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);/g, (all, body) => {
    if (body[0] === '#') {
      const code = body[1] === 'x' || body[1] === 'X' ? parseInt(body.slice(2), 16) : parseInt(body.slice(1), 10);
      return Number.isFinite(code) ? String.fromCodePoint(code) : all;
    }
    const named = NAMED_ENTITIES[body.toLowerCase()];
    return named !== undefined ? named : all;
  });
}
// ---------- Inline walker over HTML tokens (frozen rules, §23b/§23c) ----------

const KIND_TAGS = new Set(['strong', 'em', 'code', 'mark', 'sub']);

function walkTokens(tokens) {
  const out = [];
  for (let i = 0; i < tokens.length; i++) {
    const tk = tokens[i];
    if (tk.t === 'text') { out.push({ kind: 'text', value: decodeEntities(tk.v) }); continue; }
    if (tk.t === 'close') continue; // opens consume their own close
    const cls = (tk.attrs.class || '').trim();
    if (tk.tag === 'br') { out.push({ kind: 'text', value: ' ' }); continue; }
    if (tk.void || tk.tag === 'img' || tk.tag === 'hr' || tk.tag === 'col') continue; // gone
    if (tk.tag === 'sup' && /\bfootnote/.test(cls)) { i = skipSubtree(tokens, i, tk.tag); continue; } // footnote + footnoteref: subtree gone
    if (tk.tag === 'sup') {
      const [kids] = collectChildren(tokens, i, tk.tag);
      out.push({ kind: 'sup', inlines: walkTokens(kids) });
      i = closeIndex(tokens, i, tk.tag);
      continue;
    }
    if (tk.tag === 'div' && tk.attrs.id === 'footnotes') { i = skipSubtree(tokens, i, tk.tag); continue; }
    if (tk.tag === 'div' && cls === 'title') { i = skipSubtree(tokens, i, tk.tag); continue; }
    if (tk.tag === 'div' && cls === 'attribution') { i = skipSubtree(tokens, i, tk.tag); continue; }
    if (tk.tag === 'td' && /\bicon\b/.test(cls)) { i = skipSubtree(tokens, i, tk.tag); continue; }
    if (tk.tag === 'span' && /\b(menu|icon)\b/.test(cls)) { i = skipSubtree(tokens, i, tk.tag); continue; }
    if (KIND_TAGS.has(tk.tag)) {
      const [kids] = collectChildren(tokens, i, tk.tag);
      out.push({ kind: tk.tag, inlines: walkTokens(kids) });
      i = closeIndex(tokens, i, tk.tag);
      continue;
    }
    // everything else (a, kbd, cite, b regardless of class, i, p, div, span menuseq/keyseq,
    // pre, h1-6, blockquote, li, ul, ol, dl, dt, dd, table, tr, td, th, figure, ...) -> transparent
    const [kids] = collectChildren(tokens, i, tk.tag);
    out.push(...walkTokens(kids));
    i = closeIndex(tokens, i, tk.tag);
  }
  return out;
}

function skipSubtree(tokens, i, tag) {
  let depth = 0;
  for (; i < tokens.length; i++) {
    const tk = tokens[i];
    if (tk.t === 'open' && tk.tag === tag && !tk.void) depth++;
    else if (tk.t === 'close' && tk.tag === tag && --depth === 0) return i;
  }
  return i;
}

function closeIndex(tokens, i, tag) {
  let depth = 0;
  for (; i < tokens.length; i++) {
    const tk = tokens[i];
    if (tk.t === 'open' && tk.tag === tag && !tk.void) depth++;
    else if (tk.t === 'close' && tk.tag === tag && --depth === 0) return i;
  }
  return i;
}

// Merge adjacent text, collapse whitespace, drop empties, trim at boundaries.
function normalize(nodes) {
  const merged = [];
  for (const n of nodes) {
    if (n.kind === 'text') {
      const prev = merged[merged.length - 1];
      if (prev && prev.kind === 'text') prev.value += n.value;
      else merged.push({ kind: 'text', value: n.value });
    } else merged.push(n);
  }
  for (const n of merged) if (n.kind === 'text') n.value = n.value.replace(/\s+/g, ' ');
  const kept = merged.filter(n => n.kind !== 'text' || n.value.length > 0);
  const first = kept[0], last = kept[kept.length - 1];
  if (first && first.kind === 'text') { first.value = first.value.replace(/^\s+/, ''); if (!first.value) kept.shift(); }
  const last2 = kept[kept.length - 1];
  if (last2 && last2.kind === 'text') { last2.value = last2.value.replace(/\s+$/, ''); if (!last2.value) kept.pop(); }
  return kept;
}

async function inlineOf(block) {
  return normalize(walkTokens(parseTokens(await block.convert())));
}

function inlineFromHtml(frag) {
  return normalize(walkTokens(parseTokens(frag || '')));
}

function titleOf(block) {
  const t = block.getTitle();
  if (t === undefined || t === null) return null;
  const s = String(t).replace(/\s+/g, ' ').trim();
  return decodeEntities(s);
}

// ---------- Block projection (frozen schema, §23/§23c) ----------

function nonTitleChildren(node) {
  return node.getBlocks().filter(b => b.getContext() !== 'title');
}

async function projectBlock(b) {
  const ctx = b.getContext();
  switch (ctx) {
    case 'section': {
      const lvl = b.getLevel();
      if (lvl === 0) return projectBlocks(nonTitleChildren(b)); // doc-title part: split, title gone
      return [{ type: 'section', level: lvl + 1, title: titleOf(b), blocks: await projectBlocks(nonTitleChildren(b)) }];
    }
    case 'floating_title':
      return [{ type: 'section', level: b.getLevel() + 1, title: titleOf(b), blocks: [] }];
    case 'paragraph':
    case 'verse':
      return [{ type: 'paragraph', title: titleOf(b), inlines: await inlineOf(b) }];
    case 'listing':
    case 'literal':
      return [{ type: ctx, title: titleOf(b), value: b.getSource() }];
    case 'ulist':
    case 'olist': {
      const items = [];
      for (const item of b.getItems()) {
        items.push({
          inlines: inlineFromHtml(item.getText()),
          blocks: await projectBlocks(item.getBlocks()),
        });
      }
      return [{ type: ctx, items }];
    }
    case 'dlist': {
      return [{
        type: 'dlist',
        items: b.getItems().map(entry => {
          const terms = entry[0] || [];
          const desc = entry[1];
          const termInlines = [];
          terms.forEach((t, idx) => {
            if (idx > 0) termInlines.push({ kind: 'text', value: ' ' });
            termInlines.push(...inlineFromHtml(t.getText()));
          });
          return {
            termInlines: normalize(termInlines),
            definitionInlines: desc && desc.getText() ? inlineFromHtml(desc.getText()) : [],
          };
        }),
      }];
    }
    case 'admonition': {
      const style = String(b.getStyle()).toUpperCase();
      const kids = await projectBlocks(nonTitleChildren(b));
      return kids.length > 0
        ? [{ type: 'admonition', style, blocks: kids }]
        : [{ type: 'admonition', style, inlines: await inlineOf(b) }];
    }
    case 'example':
    case 'sidebar':
      return [{ type: ctx, title: titleOf(b), blocks: await projectBlocks(nonTitleChildren(b)) }];
    case 'quote': {
      const kids = await projectBlocks(nonTitleChildren(b));
      return kids.length > 0
        ? [{ type: 'quote', title: titleOf(b), blocks: kids }]
        : [{ type: 'paragraph', title: titleOf(b), inlines: await inlineOf(b) }]; // fallback (no corpus hit expected)
    }
    case 'table':
      return [{ type: 'table', title: titleOf(b) }];
    case 'image':
      return [{ type: 'image', title: titleOf(b), target: b.getAttribute('target') }];
    case 'thematic_break':
      return [{ type: 'thematicBreak' }];
    case 'comment':
    case 'anchor':
    case 'page_break':
    case 'toc':
    case 'attributeEntry':
    case 'inline_anchor':
      return [];
    case 'preamble':
      // Container for content before the first section; project transparently
      // (Java side has no preamble concept — same blocks at document level).
      return projectBlocks(nonTitleChildren(b));
    default:
      throw new Error('unhandled block context: ' + ctx);
  }
}

async function projectBlocks(blocks) {
  const out = [];
  for (const b of blocks) out.push(...(await projectBlock(b)));
  return out;
}

// ---------- Main ----------

async function main() {
  const mod = require('@asciidoctor/core');
  const asc = typeof mod === 'function' ? mod() : mod;
  fs.mkdirSync(OUT, { recursive: true });
  for (const { dir, prefix } of CORPUS) {
    for (const f of fs.readdirSync(dir).filter(f => f.endsWith('.adoc') && !SKIP.has(f)).sort()) {
      const src = fs.readFileSync(path.join(dir, f), 'utf8');
      const doc = await asc.load(src, { base_dir: path.dirname(path.join(dir, f)), safe: 'safe' });
      const blocks = await projectBlocks(doc.getBlocks());
      const key = prefix + f.slice(0, -'.adoc'.length);
      fs.writeFileSync(path.join(OUT, key + '.json'), JSON.stringify({ blocks }, null, 2) + '\n');
      console.log('wrote', key + '.json', '(' + blocks.length + ' blocks)');
    }
  }
}

main().catch(e => { console.error(e); process.exit(1); });