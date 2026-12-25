---
idPrefix: LC
---

# AsciiDoc Syntax Coverage

*Status: ✅ done — except UC-LC-10 (conformance, Oracle-Deltas offen, see open points)* · Architecture: [syntax-coverage-architecture.md](syntax-coverage-architecture.md) · Technical home: `bundles/com.vogella.asciidoc.lsp.server` (packages `com.vogella.asciidoc.lsp.server`, `…server.parser` and `…server.render`)

## Goal

Extend the AsciiDoc understanding of the language server — one shared syntax layer that feeds both the LSP features and the preview — from the current subset to the basic syntax of AsciiDoc, including escaping and passthroughs.
Every construct below is recognized identically in the preview and in all LSP features; the features documented in [features.adoc](features.adoc) keep working unchanged.

Explicitly out of scope for now, although the design must allow adding them later without rework (see the architecture doc): conditionals (`ifdef::`, `ifndef::`, `ifeval::`), callouts, document regions (`tag::x[]`/`end::x[]`), include filters (`lines=`, `tag=`), curved-quote notations, the legacy `$$…$$` / `` ``…`` `` passthroughs (not part of the AsciiDoc pre-spec), and character-reference normalization (`&sect;` → `&#167;`).

## Rules

### R-LC-1: Backslash escaping — ✅

A backslash before a character that could start markup, a character replacement, a macro or an attribute reference disables that interpretation and is removed from the output; two backslashes escape two adjacent characters (e.g. `\\__`).
Escaping works everywhere inline formatting works: paragraphs, headings, block titles, table cells and list items.
A literal `+` that would open a passthrough is written `\+` or `{plus}`.

### R-LC-2: Inline passthroughs — ✅

Per the pre-spec substitution groups, three levels exist:

* `+text+` and `++text++` — *character data*: only HTML special characters (`<`, `>`, `&`) are escaped; no quotes, attribute references, replacements or macros are applied inside. The result is not monospace.
* `+++text+++` — *raw*: no substitution at all; the content is passed through as-is (raw HTML/XML).
* `pass:[text]` — no substitution by default; `pass:c,q,a,r,m,p,n,v[…]` (comma-separated shorthand per the spec) enables exactly the listed substitution steps. `pass:[]` is the only macro processed in the document header.

### R-LC-3: Inline quotes — ✅

The quote styles of the pre-spec, each also in its double-constrained form where it exists:

| Style | Notation | Output |
|---|---|---|
| emphasis | `_word_`, `__word__` | `<em>` |
| strong | `*word*`, `**word**` | `<strong>` |
| monospace | `` `word` `` (constrained and unconstrained) | `<code>` |
| mark | `#word#` (unconstrained) | `<mark>` |
| superscript | `^word^` | `<sup>` |
| subscript | `~word~` | `<sub>` |

Markup may nest (`*bold with _italic_*`); inner styles are recognized inside outer ones.

### R-LC-4: Character replacements — ✅

The default replacements of the pre-spec, rendered as the Unicode character (not as a numeric reference):

| Syntax | Renders as |
|---|---|
| `(C)`, `(R)`, `(TM)` | ©, ®, ™ |
| `--` | em dash —, but only between word characters, between a word character and a line boundary, or flanked by spaces; flanked-by-spaces uses thin spaces around it, otherwise the em dash carries a zero-width space (per spec, so line breaking works) |
| `...` | ellipsis … (followed by a zero-width space per spec) |
| `->`, `=>`, `<-`, `<=` | →, ⇒, ←, ⇐ |
| `Sam's` | typographic apostrophe ’ |

### R-LC-5: Footnotes — ✅

`footnote:[text]` defines a footnote at the reference location; `footnote:id[text]` defines it under an id; `footnote:id[]` references an earlier footnote (empty brackets required; if id and text are both given and the id exists, the text is ignored).
Footnotes are endnotes: their text is collected and rendered as a numbered list at the end of the document, numbered consecutively across the whole document; a reused footnote keeps its original number.
Formatting markup inside footnote text is processed.
Footnotes in headings are not supported (the spec does not support them either): they render as plain text; support is deferred for later.

### R-LC-6: List continuation — ✅

A line containing only `+` directly after a list item continues that item: the following paragraph or block attaches to the item instead of ending the list.
A standalone `+` outside a list context is literal text (this changes the old behaviour, which silently skipped the line).

### R-LC-7: One syntax recognition — ✅

Escaped constructs and passthrough content never produce macros, links, anchors, diagnostics or completions.
Preview and every LSP feature derive their understanding from the same parsed document (architecture doc), so a construct cannot be a link in one feature and escaped text in another.

### R-LC-8: Graceful degradation — ✅

Carried over from [features.adoc](features.adoc): anything the syntax layer does not know renders as plain text and never throws; the server never fails on malformed input.

## Use cases

Every use case is covered by at least one test that carries its id as a marker (`// UC-LC-…`).

#### UC-LC-1: Escaped markup stays literal — ✅

```gherkin
Given the document contains the paragraph "Use \*Stars\* carefully"
When the document is rendered for the preview
Then the paragraph shows the text "*Stars*" without emphasis
  And no strong element is produced for it
```

#### UC-LC-2: Escaped attribute reference stays literal — ✅

```gherkin
Given the document defines the attribute "name" with value "value"
  And a paragraph contains the text "\{name}"
When the document is rendered
Then the paragraph shows the literal text "{name}"
```

#### UC-LC-3: Raw and step-selected passthroughs — ✅

```gherkin
Given a paragraph contains "+++<b>raw</b>+++"
  And a second paragraph contains "pass:[<i>italic</i>]"
When the document is rendered
Then the HTML of the first paragraph contains the raw markup <b>raw</b>
  And the HTML of the second paragraph contains the markup <i>italic</i>
```

#### UC-LC-4: Character-data passthrough keeps content unformatted — ✅

```gherkin
Given a paragraph contains the text "+<b>bold</b>+"
When the document is rendered
Then the output shows the escaped text &lt;b&gt;bold&lt;/b&gt;
  And neither bold nor monospace formatting is applied
```

#### UC-LC-5: Quote styles including nesting — ✅

```gherkin
Given a paragraph contains "*bold with _italic_* and `code`"
When the document is rendered
Then the output contains a strong element that wraps an em element
  And the output contains a code element for "code"
```

#### UC-LC-6: Character replacements — ✅

```gherkin
Given a paragraph contains "(C) (TM) a -- b go... now ->"
When the document is rendered
Then the output contains the characters © and ™
  And "a -- b" contains an em dash
  And "go... now" contains an ellipsis character
  And "->" contains a right arrow
```

#### UC-LC-7: Footnote definition, reuse and endnote list — ✅

```gherkin
Given a paragraph contains "footnote:note1[Reusable note]"
  And a later paragraph contains "footnote:[Plain note]"
  And an even later paragraph contains "footnote:note1[]"
When the document is rendered
Then the document ends with a footnote list
  And the first and third reference point to the same numbered entry "Reusable note"
  And the second reference points to its own numbered entry "Plain note"
```

#### UC-LC-8: List continuation attaches the next block — ✅

```gherkin
Given an unordered list whose last item ends with a line containing only "+"
  And a paragraph follows that line
When the document is rendered
Then the paragraph is part of the last list item
  And the list is not closed before it
```

#### UC-LC-9: Escaped macro is invisible to LSP features — ✅

```gherkin
Given a paragraph contains "\link:missing.adoc[no link]"
When the language server computes document links for the document
Then no document link is reported for the escaped macro
```

#### UC-LC-10: Conformance against external references — ❌

```gherkin
Given the test bundle holds vendored conformance fixtures for the covered constructs
When the conformance tests run
Then the shared syntax layer matches every committed expected result
  And the coverage matrix in the architecture doc lists every excluded fixture with its reason
```

## Open points

See [open-points.md](open-points.md).