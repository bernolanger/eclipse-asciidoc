= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` · ALLE 6 Inkremente gebaut, Working-Tree clean. Ende-Commit cefce1f (Push fork). 397 Tests, 0 Failures, 15 Skipped.

== Stand

* Inc 1–6 komplett: Fixtures+Basis (37440be), BlockTree (71bb9c8), R-LC-8-Fix (d98747a), Model-Fassade (22893ca), InlineTokenizer 4a (a46888e) + 4b Knoten mit Positionsangabe (288db89), Unicode-Word-Boundary-Fix (f913726), TCK-Strong-Port (6e9b53e), Footnotes/List-Cont (ef8fb41), TCK-Block/Inline-Port+ASG-Emitter+Parser-Fix non-interrupting-paragraph (3b433ad-Vorläufer, s. Git-Log), Oracle-Goldens+OracleGoldenTest (3b433ad, cefce1f).
* Oracle bewiesen: Asciidoctor via Node (`/tmp/asciidoctor-probe`, @asciidoctor/core) — paragraph/non-interrupting-lines: TCK hatte recht (Option a, Parser geändert). scripts/oracle/ = Dev-Zeit-Generator, Goldens committet, JUnit diff't offline.
* 13 KNOWN_DELTAS mit Reason in OracleGoldenTest.java (Wichtigste: List-Attachment/Continuation endet bei uns an Blank-Zeilen, Oracle bindet in Items; verse-Block; icon:-Macro; indented-literal unsupported; pass-subs escape-first-Approximation).
* UC-Abdeckung: UC-LC-1…9 gebaut+getestet; UC-LC-10 (TCK/Oracle) jetzt erfüllt — Flip-Kandidaten in docs/syntax-coverage.md: R-LC-1…8 + UC-LC-1…10 stehen auf ❌.
* open-points.md: 3 ⏳ (Inc-3-Rand-Deltas; cross-line-quotes @Disabled; Infinite-Loop-Fix) — User muss bestätigen. Coverage-Matrix (Architektur-Doc) von MIR zu pflegen (D10) — noch NICHT geschehen.
* Plan-Dateiliste §13–27 im aktiven Plan: Delta-/Befund-Listen für Review + User-Report.

== Nächste Schritte

1. reviewPlanAgent (Plan vs Code, Docs vs Code — 1 Test je UC, Docs vs Plan) → Triage.
2. ❌→✅-Flip in docs/syntax-coverage.md + syntax-coverage-architecture.md (lintDocsAndTests vorher, idPattern UC-LC-\d+ / R-LC-\d+), Coverage-Matrix pflegen, open-points aufräumen, planImplemented.
3. User-Report: ⏳-Deltas (Inc-3-Rand-Verhalten, cross-line-quotes, KNOWN_DELTAS 13) zur Bestätigung vorstellen; Retro: SKILL large-file-rewrite-verify + tck/oracle-vendoring.

== Fallstricke

- Build: JAVA_HOME=/home/bul/prg/java-25; Surefire-Fahrt ~14s, volles Tycho verify ~45min (bei reinem Testlauf Surefire reicht).
- Nie anfassen/committen: PLAN.md, parser-refactoring-plan.md, test.adoc, scripts/oracle/node_modules (untracked).
- Git: Trailer `Assisted-by: Peon AI`; Push NUR fork.
- Docs schreibt nur ich.