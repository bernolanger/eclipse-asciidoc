= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` · SLICE "AsciiDoc Syntax Coverage" FERTIG + archiviert (peon-plan/archive/2026-12-25-18-14-done.md). Nicht gemerged (wartet auf User-Auftrag). Letzter Commit a484a2d (TCK-Update-Skript), alle Commits auf Remote `fork` gepusht.

== Stand

* Feature umgesetzt: R-LC-1…8 + UC-LC-1…9 ✅ (397 Tests grün, 15 Skipped = 13 KNOWN_DELTAS + 2 @Disabled cross-line). UC-LC-10 bleibt ❌ bis User die Oracle-KNOWN_DELTAS + Inc-3-Rand-Deltas bestätigt. Lint 0 Findings (idPrefix: LC im Frontmatter von syntax-coverage.md; Docs auf Markdown-Headings umgestellt).
* Review (CONCERNS, 4 MEDIUM) abgearbeitet; Coverage-Matrix im Architektur-Doc von mir gepflegt (D10).
* TCK-Fragen des Users beantwortet: kein JAR — 88 vendored Testdaten (tck/, EPL-2.0, Commit 641f7ccd/641d9ee), ASG-Emitter testseitig in Java, gson via lsp4j.jsonrpc. TCK-Updates: `scripts/tck/update-tck.sh` (Scope tests/block + tests/inline, Preprocessor excluded; --dry-run; Retry wegen GitLab-429; eine gemeinsame SHA im tck/README; idempotent verifiziert). Danach Port-Tests laufen + neue Fälle klassifizieren.
* Oracle-Verzeichnis (User-Frage, beantwortet): `tests/.../oracle/doctest/` = vendored asciidoctor-doctest-Inputs (MIT), `tests/.../oracle/golden/` = 65 committete Goldens (JSON, aus scripts/oracle/generate-goldens.cjs via @asciidoctor/core, Node dev-time only), OracleGoldenTest diff't offline. OracleProjection.java spiegelt den JS-Scanner.

== Nächste Schritte

1. User-Entscheidungen open-points.md: (a) 13 Oracle-KNOWN_DELTAS (bes. List-Attachment-Tiefe → R-LC-6) annehmen/akzeptieren, (b) 6 Inc-3-Rand-Deltas bestätigen, (c) cross-line-quotes Backlog. Danach UC-LC-10 flippt auf ✅.
2. Merge auf main NUR auf User-Auftrag (Squash, Branch löschen).
3. Retro offen: SKILL large-file-rewrite-verify (Dev-Vorschlag), evtl. tck/oracle-vendoring-Skill; memory*-Tools-Check.
4. Product-Vision (docs/product-vision.md) fehlt — bei Gelegenheit vorschlagen.

== Fallstricke

- Build: JAVA_HOME=/home/bul/prg/java-25; Surefire ~14s, volles Tycho verify ~45min.
- Nie anfassen/committen: PLAN.md, parser-refactoring-plan.md, test.adoc, scripts/oracle/node_modules (ignoriert).
- Git: Trailer `Assisted-by: Peon AI`; Push NUR fork, nie origin/main.
- Docs schreibt nur ich; Linter: exakte `// UC-LC-n`-Markerzeilen in Tests (R-IDs = VERWAIST), Markdown-Headings.
- Asciidoctor-Oracle lokal: /tmp/asciidoctor-probe (@asciidoctor/core unter Node v22.19.0 funktioniert; convert() ist async).