= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` · Commits: 37440be (Inc 1) → 71bb9c8 (Inc 2) → d98747a (Mini-Fix R-LC-8) → 22893ca (Inc 3), alle auf `fork` gepusht.

== Stand

* Plan abgenommen (D9 Fixtures flach, D10 Coverage-Matrix = nur Jon pflegt, D5 präzisiert: "+"-Skip nur Charakterisierung).
* **Inc 1 ✅ gebaut** (nicht flipped — Flip erst nach Slice-Review): FixtureDiffTest (12 Paare, @TestFactory statt @ParameterizedTest — junit-jupiter-params fehlt in Target-Plattform, MANIFEST bleibt), FuzzRobustnessTest (Seed 20261225, 115 Fälle). Abweichung kassiert: link:-Macro bewusst NICHT im Baseline-Korpus (Bare-URL-Pass mangled; tempDir nichtdeterministisch) → Charakterisierung in Inc 4.
* **Inc 2 ✅ gebaut**: SharedParser/BlockTree/Rule-Table neu (parser-Package), Renderer konsumiert Tree für Blöcke, applyInline unverändert. Erstlauf des Devs ist am Kontextlimit gescheitert (Zwischenstand unkommentiert, nicht kompilierbar) → clearDev + Fortsetzungs-Auftrag; Behobene Bugs: OOM-Infinite-Loop THEMATIC_BREAK, 8× Matcher.group() ohne matches(), STYLE-Farb-Tipp.
* **Mini-Fix ✅ (d98747a)**: Infinite-Loop einrückte `[foo]`-Zeile (R-LC-8), aus Dev-Beobachtung, in open-points als ⏳ festgehalten.
* **Inc 3 ✅ gebaut (22893ca)**: DocumentModel leitet Headings/Anchors/Attributes/BlockRanges aus Tree; MACRO-Scanning temporär als Regex im Model bis Inc 4 (meine Entscheidung, dokumentierte Übergabe); Comment als eigener Block-Typ; Line-Ranges am Block.
* **Inc-3-Rand-Deltas (⏳ open-points, PO-Sichtung)**: Dev hat 6 ungetestete Verhaltens-Deltas deklariert statt sie zu fragen. Spec-Check (searchAgent): exakter Delimiter-Match ist SPEC-KONFORM (docs.asciidoctor.org + Asciidoctor reader.rb exakter Vergleich) → Altmodel war zu lax. Rest (inline-Anker raus, `|====`, `//// foo`, Attr-Namen, `[[a]] and [[b]]`) überwiegend spec-Näherung, User-Bestätigung offen.
* 214 Tests grün nach Inc 3.

== Nächste Schritte

1. Inc 4 freigeben (InlineTokenizer ersetzt applyInline-Regex-Kette + Sentinels; R-LC-1…4; UC-LC-1…6 + UC-LC-9 escapeter Macro unsichtbar für LSP; \| in Tabellen; link:-Macro-Charakterisierung aus Inc 1 nachliefern; MACRO-Regex im Model durch Token-Spans ersetzen). ACHTUNG Dev-Kontextlimit: Auftrag in 2 Hälften splitten (4a Pipeline+Escaping+Passthrough, 4b Quotes+Replacements+Macros/Links), ggf. clearDev dazwischen.
2. Inc 5 (Footnotes, List-Continuation; Fixture-Update "+" dokumentiert), dann Inc 6 (TCK/Oracle/Matrix — Matrix-Deltas nur als Report an mich).
3. Nach Slice-Ende: reviewPlanAgent, dann ❌→✅-Flip (lintDocsAndTests vorher), planImplemented, open-points/⏳-Deltas dem User vorstellen.
4. Retro: Dev-SKILL-Vorschlag "large-file-rewrite-verify" (Read-back nach >200-Zeilen-Rewrites hat Checkbox-Tippfehler gefangen) → Skill anlegen?

== Fallstricke

- Build: `JAVA_HOME=/home/bul/prg/java-25` zwingend; Tycho langsam (timeout hoch).
- Nie anfassen/committen: `PLAN.md`, `parser-refactoring-plan.md`, `test.adoc` (untracked).
- Git: Commit-Trailer `Assisted-by: Peon AI`; Push NUR Remote `fork`, nie `origin`, nie main.
- Zero neue Dependencies (auch nicht Test-zeit: kein junit-jupiter-params!). Fixtures UTF-8.
- Docs schreibt nur ich; Dev meldet Matrix-Deltas/Abweichungen im Report.
- Dev-Kontextlimit: große Increments in Hälften aufteilen.