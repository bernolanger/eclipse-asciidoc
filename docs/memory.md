= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` · SLICE FERTIG: alle 6 Inkremente gebaut, Review (CONCERNS, 4 MEDIUM) abgearbeitet, ❌→✅ geflippt (UC-LC-10 bleibt ❌: Oracle-KNOWN_DELTAS + cross-line-Skip offen). Lint 0 Findings. Letzter Code-Commit cf89091 (Marker-Fix). Docs-Commit folgt.

== Stand

* Feature "AsciiDoc Syntax Coverage" umgesetzt: SharedParser/BlockTree/Rule-Table (parser-Package), InlineTokenizer mit Inline-Knoten + Quellpositionen (Renderer = Serializer, DocumentModel = Fassade, MACRO-Regex raus), R-LC-1…8 + UC-LC-1…9 ✅ (397 Tests grün, 15 Skipped = 13 KNOWN_DELTAS + 2 @Disabled cross-line).
* 3-Schichten-Teststrategie steht: Fixture-Baseline (21 Paare), Fuzz (Seed 20261225), TCK-Port (strong 27 + block/inline, EPL-2.0 vendored), Asciidoctor-Oracle (scripts/oracle, Node, Goldens committet, OracleGoldenTest offline).
* Review-Nacharbeit erledigt: M1 open-points entsorgt/aktualisiert, M2 R-LC-7-Marker (dann als Prosa, Linter kennt nur UC-IDs), M3 Architektur-Doc-Pipeline-Korrektur (post-replacements in replacements integriert), Marker an Linter-Format angepasst (cf89091), Coverage-Matrix von mir gepflegt (D10), Syntax-Docs auf Markdown-Headings umgestellt (idPrefix: LC Frontmatter).
* Oracle-Faktum: Asciidoctor unter Node läuft (/tmp/asciidoctor-probe); paragraph/non-interrupting-lines → TCK hatte recht, Parser gefixt.

== Nächste Schritte (User-Input nötig)

1. open-points.md ⏳/❓ dem User vorstellen zur Bestätigung: Inc-3-Rand-Deltas (6, teils spec-konform verifiziert) · cross-line-quotes (Backlog) · 13 Oracle-KNOWN_DELTAS (bes. List-Attachment/Continuation-Tiefe — betrifft R-LC-6-Umfang) → UC-LC-10 flippt erst danach auf ✅.
2. Merge auf main NUR auf User-Auftrag (Squash, Branch löschen) — nicht geschehen.
3. Retro offen: SKILL large-file-rewrite-verify (Dev-Vorschlag) + evtl. tck/oracle-vendoring-Skill; memory*-Tools-Check.

== Fallstricke

- Build: JAVA_HOME=/home/bul/prg/java-25; Surefire-Fahrt ~14s, volles Tycho verify ~45min.
- Nie anfassen/committen: PLAN.md, parser-refactoring-plan.md, test.adoc, scripts/oracle/node_modules (jetzt ignoriert).
- Git: Trailer `Assisted-by: Peon AI`; Push NUR fork.
- Docs schreibt nur ich; Linter will Markdown-Headings + exakte `// UC-LC-n`-Markerzeilen (R-IDs in Tests = VERWAIST).