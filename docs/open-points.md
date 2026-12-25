= Open Points

Genau ein Status je Punkt: ❓ offen · ⏳ selbst entschieden, Rückversicherung steht aus · 🔒 geklärt.

[#op-plan-file]
== fate of parser-refactoring-plan.md — ❓

The untracked maintainer proposal at the repo root is absorbed into link:syntax-coverage-architecture.md[the architecture doc], which now links it. Keep it at the root (then the link stays), or delete it after the absorption (then the link must go too)? Owner decision needed.

[#op-footnotes-headings]
== Footnotes in headings — ❓

The spec does not support footnotes in headings. Options: render them as plain text (graceful degradation, R-LC-8) or emit a diagnostic. No rule yet — decide when R-LC-5 is built.

[#op-plus-literal]
== Standalone "+" outside list context becomes literal text — ⏳

Decided: follow the spec (list continuation only; elsewhere literal "+"), changing today's silent skip. Derived from the pre-spec (list continuation) — flag if the maintainer prefers the old tolerance.

[#op-tck-in-process]
== TCK comparison in-process, Node harness optional — ⏳

Decided: vendor TCK tests + expected ASG, compare in Java tests via a test-side ASG emitter; the Node harness (adapter CLI, node ≥ 25.8) is only an optional CI extra. Derived from: no new runtime/test-platform dependencies, TCK is alpha.

[#op-replacements-unicode]
== Replacements render as Unicode characters, not numeric references — ⏳

Asciidoctor emits decimal character references; we render the actual characters (equivalent in HTML5, friendlier for the preview). Golden comparison normalizes both forms. Derived from: output contract is our preview, goldens compare semantics.