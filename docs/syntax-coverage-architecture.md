= Syntax Coverage Architecture

*Status: ✅ done (UC-LC-10-Teil offen: Oracle-KNOWN_DELTAS + cross-line-Skip, see open points)* ·Feature: link:syntax-coverage.md[syntax-coverage.md] ·Technical home: `bundles/com.vogella.asciidoc.lsp.server` (packages `com.vogella.asciidoc.lsp.server`, `…server.parser`, `…server.render`)

== Responsibility split

One shared syntax layer owns "what does this AsciiDoc text contain"; today that knowledge is duplicated in `AsciidocHtmlRenderer` (regex chain with sentinel placeholders) and `AsciidocDocumentModel` (own patterns), which drift apart and make every new syntax a two-place change.

```mermaid
flowchart TD
    A[.adoc text] --> P[SharedParser]
    P --> T[BlockTree<br/>blocks with inline token spans<br/>+ source offsets]
    T --> R[HtmlRenderer<br/>BlockTree to HTML]
    T --> M[DocumentModel facade]
    M --> LSP[LSP features<br/>symbols · folding · diagnostics<br/>document links · hover · completion]
    R --> PV[asciidoc/preview request]
```

* *SharedParser* turns document text into a *BlockTree*: blocks (paragraph, list with nested items, table, delimited block, section, admonition, image, include, comment, …) whose inline content is a list of *token spans* (text, escape, passthrough, quote, attribute ref, replacement, macro, link). Block-start decisions live once, in a rule table, so each past block-parsing bug becomes a one-line decision plus one test.
* *InlineTokenizer* runs the substitution pipeline in spec order: extract passthroughs as placeholders → special characters (backslash escapes) → quotes → attribute references → replacements (incl. post-replacements, e.g. Sam's→’) → macros; passthrough content is re-inserted per its substitution level. Every token span carries its source offsets, so LSP ranges stay exact.
* *HtmlRenderer* renders the tree to HTML; the regex chain and the sentinel-character placeholders are gone. The visible output contract (classes, structure) stays as documented in features.adoc except where syntax-coverage.md changes it.
* *DocumentModel* becomes a facade over the tree: headings, anchors, macros and attributes are derived from it instead of re-scanned with own patterns.

Escaping and passthroughs are impossible in the current design because attribute substitution runs before formatting and formatting runs after HTML escaping; the pipeline order above is exactly the fix, and it is specified behaviour (R-LC-1…R-LC-4), not an implementation detail.

== Extensibility (requirement from the owner)

Conditionals, callouts, regions and include filters are deliberately deferred, but they must be addable later without rework: syntax constructs are declared once (block rule table entries; inline token rules in the pipeline), and a construct that the renderer does not know maps to the graceful-degradation rule (R-LC-8). No construct may be hard-coded in renderer and model separately.
An optional pluggable backend (Asciidoctor CLI, AsciidoctorJ/JRuby, vendored Asciidoctor.js) is *not* planned: the built-in renderer with zero new runtime dependencies stays the one and only path.

== Test strategy

Three layers, none of them a runtime dependency (constraint: zero new runtime dependencies; AsciidoctorJ/JRuby is rejected — see features.adoc):

1. *Eclipse TCK (structural conformance).* The AsciiDoc Language project at gitlab.eclipse.org/eclipse/asciidoc-lang provides an ASG JSON schema (`asg/schema.json`) and, in the separate repo `asciidoc-tck`, real test cases: `<test>-input.adoc` + expected ASG JSON, organized per construct (`block/paragraph`, `block/list/…`, `inline/span/strong`, …). We vendor the tests for the constructs we cover, and a test-side ASG emitter maps our BlockTree to the expected JSON shape; comparison runs in-process, no Node needed at test time. The TCK's Node harness (adapter CLI over stdin/stdout, node ≥ 25.8) stays optional for CI. Caveats, verified: the TCK is `1.0.0-alpha.0`, covers only paragraphs/lists/sections/strong spans/preprocessor so far — *no* tests yet for quotes, passthroughs or macros — and declares EPL-2.0 in package.json without a root LICENSE file. Uncovered/excluded tests are tracked, not deleted (see coverage matrix below).
2. *Asciidoctor as development-time oracle (behavioural goldens).* A dev script (Asciidoctor.js via npm, or the Ruby gem) renders/parses a fixture corpus once; results are normalized, committed as goldens; JUnit diffs against them offline. Fixture corpus: bug-report cases become fixture pairs (input + expected), plus the MIT-licensed examples from `asciidoctor-contrib/asciidoctor-doctest` (`data/examples/asciidoc/*.adoc`, attribution in the fixture README) as breadth. Goldens compare per construct, never whole real-world documents (our HTML structure differs by design).
3. *Robustness.* Property/fuzz test: random and mutated input never throws and always terminates (R-LC-8).

Existing hand-written tests stay as regression; every UC in the feature doc gets a test carrying its `// UC-LC-…` marker.

=== Coverage matrix (living table, updated per increment)

| Source | State | Note |
|---|---|---|
| TCK block/paragraph, block/section, block/list, inline/span/strong | ✅ vendored + ported | TckBlockInlinePortTest + TckStrongPortTest; 1 Skip: cross-line strong span (tokenization is line-based, open point) |
| TCK block/header, block/sidebar, block/listing | ✅ vendored + ported | checked at vendoring time; header-recursive fix included |
| TCK preprocessor/conditional, ifeval, include | excluded | conditionals/regional includes out of scope (feature doc) |
| TCK inline quotes/passthrough/macros | n/a | no TCK tests exist yet (alpha, verified 2026-12) |
| asciidoctor-doctest examples | ✅ vendored (22 files) | MIT, attribution in scripts/oracle; preprocessor-dependent files excluded |
| Asciidoctor oracle goldens (new constructs) | ✅ generated + committed | scripts/oracle (dev-time, Node), OracleGoldenTest diffs offline: 30 pass, 13 KNOWN_DELTAS with reasons in the test (user decision open) |
| Bug/edge fixtures (fixture pairs) | ✅ baseline + goldens | 21 fixture goldens; plus-standalone baseline updated deliberately per R-LC-6 |

== Implementation increments (each builds green)

1. Fixture infrastructure: `.adoc` + expected-output fixture pairs, diff test harness, fuzz test skeleton. No behaviour change.
2. Block parsing separation: rule table, BlockTree for blocks, renderer consumes tree; existing tests green (lists and tables first — they carry the most recent bug fixes, so the restructure must prove itself there before the rest follows).
3. DocumentModel from BlockTree: LSP features unchanged, patterns deduplicated.
4. InlineTokenizer replaces the regex chain; escaping, passthroughs, quotes, replacements (R-LC-1…R-LC-4), including escaped `\|` in table cells, with their UC tests.
5. Footnotes and list continuation (R-LC-5, R-LC-6).
6. Conformance vendoring: TCK subset + ASG emitter, oracle goldens, coverage matrix filled (UC-LC-10).