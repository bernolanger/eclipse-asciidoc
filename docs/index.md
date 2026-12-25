= eclipse-asciidoc — Docs

Map of the topics; details live in the linked docs.

== Features

* link:features.adoc[Editor & Language Server — current state] — what the editor supports today (implemented + tested), ✅ baseline.
* link:syntax-coverage.md[AsciiDoc Syntax Coverage] — ✅ done (UC-LC-10 offen): escaping, passthroughs, quotes, replacements, footnotes, list continuation; one shared syntax layer for LSP and preview.

== Architecture & decisions

* link:syntax-coverage-architecture.md[Syntax Coverage Architecture] — ✅ done: SharedParser/BlockTree, substitution pipeline, test strategy (TCK, Asciidoctor oracle, fuzz), coverage matrix.

== Administration

* link:open-points.md[Open Points] — ❓/⏳/🔒.
* link:maven-central.md[Maven Central publishing].