= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` (von main).

== Stand

* SOLL für Syntax-Coverage abgenommen: `docs/syntax-coverage.md` (R-LC-1…8, UC-LC-1…10, ❌), Architektur in `docs/syntax-coverage-architecture.md` (SharedParser/BlockTree, 6 Inkremente). open-points.md leer.
* User-Entscheidungen 2026-12-25: ifdef/Callouts/Regionen/Include-Filter raus (erweiterbar bleiben) · Footnotes in Headings = Plain-Text, vertagt · `parser-refactoring-plan.md` (root, untracked) ignorieren, nicht referenzieren, nicht veröffentlichen — Docs verlinken sie nicht mehr.
* Build: `JAVA_HOME=/home/bul/prg/java-25` (Default Java 21 scheitert: "Unknown OSGi execution environment: JavaSE-25"). `PLAN.md` gehört dem Maintainer — nie ändern. Commit-Trailer `Assisted-by: Peon AI`.

== Nächste Schritte

1. Plan (Plan-Agent) für Inkrement 1: Fixture-Infrastruktur + Listen/Tabellen-PoC; Abnahme gegen Docs.
2. Dann Build je Inkrement, Review nach Fertigstellung.

== Fallstricke

* Zwei Parser-Welten existieren parallel (`AsciidocHtmlRenderer` Regex-Kette mit Sentinel-Zeichen, `AsciidocDocumentModel` eigene Patterns) — jede Syntax bisher zweimal gepflegt; das ist der Kern dessen, was Inkrement 2–4 zusammenführt.
* `+` als Page-Break-Skip im Renderer ist Spec-Falsch (nur List Continuation) — bewusster Verhaltenswechsel in R-LC-6.
* TCK (`asciidoc-tck`, Eclipse) ist Alpha: keine Tests für Quotes/Passthroughs/Macros — für neue Syntax nur Oracle-Goldens.