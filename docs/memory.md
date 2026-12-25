= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` · Commits: 37440be (Inc 1) → 71bb9c8 (Inc 2) → d98747a (Fix R-LC-8) → 22893ca (Inc 3) → 99c84b3 (docs) → a46888e (Inc 4a) → 288db89 (Inc 4b) → f913726 (Fix Unicode-Word-Boundary) → 6e9b53e (TCK-Strong-Port) → ef8fb41 (Inc 5), alle auf `fork`. 341 Tests grün, 1 Skip (TCK multiple-lines).

== Stand

* Inc 1–5 gebaut (Detail: Git-Log + Plan §13–16). Inc 4b vom User verschärft: InlineTokenizer liefert Inline-Knoten mit Quellpositionen (InlineNode.Markup trägt srcStart/srcEnd), Renderer+DocumentModel lesen denselben Baum, MACRO-Regex im Model raus (UC-LC-9). Sam's→’ in R-LC-4.
* TCK-Strong-Port: 27/27 strong-Fälle + no-markup vendored (EPL-2.0, Commit 641f7ccd) unter tests/.../tck/, ASG-Goldens aus dem Repo selbst (output.json, location/col 1-based) — 26 direkt grün, 1 @Disabled (cross-line, open-points ⏳). TCK-Bug-Light bei uns gefunden: Java-\w ASCII-only → UNICODE_CHARACTER_CLASS-Fix (f913726).
* Inc 5: Footnotes (endnotes, ID-Reuse, Headings→Plain) + List-Continuation; Baseline-Fixture plus-standalone dokumentiert aktualisiert (D5/R-LC-6). Mikro-Entscheidungen Dev (footnote:[] leer/undefinierte Refs → Literal gem. R-LC-8) kassiert.
* User-Frage TCK beantwortet (Katalog inzwischen ~150 Tests, aber nur strong-Suite inline; emphasis/monospace/mark/sup/sub/passthroughs/replacements/links weiter NICHT im TCK → Inc-6-Oracle bleibt nötig).
* open-points.md: 3 ⏳ (Inc-3-Rand-Deltas, cross-line-quotes, Infinite-Loop-Fix d98747a) — User-Vorstellung am Ende.

== Nächste Schritte

1. Inc 6 in zwei Hälften freigeben (Dev-Kontextlimit): 6a = TCK-Subset-Vendoring (block/inline, OHNE preprocessor — ifdef/ifeval/include sind raus) + test-seitiger ASG-Emitter (in-process, gegen output.json der TCK-Tests) + Vergleichstests. 6b = Asciidoctor-Oracle: Dev-Zeit-Skript (Node v22.19.0 vorhanden, npm; @asciidoctor/core), Goldens für asciidoctor-doctest-Korpus (MIT) + Bug-Fixtures erzeugen, committen, JUnit diff't offline; danach MELDE ich die Coverage-Matrix-Deltas selbst ins Architektur-Doc (D10 — kein Agent schreibt Docs).
2. Danach Slice-Review: reviewPlanAgent (Plan vs Code, Docs vs Code, Docs vs Plan) → Triage → ❌→✅-Flip (lintDocsAndTests vorher) → planImplemented → open-points/⏳-Deltas + Delta-Liste (§13/14/16 im Plan) dem User vorstellen.
3. Retro: Dev-SKILL-Vorschlag "large-file-rewrite-verify"; Skill "tck-oracle-vendoring"?) prüfen.

== Fallstricke

- Build: `JAVA_HOME=/home/bul/prg/java-25` zwingend; Tycho langsam.
- Nie anfassen/committen: `PLAN.md`, `parser-refactoring-plan.md`, `test.adoc`.
- Git: Trailer `Assisted-by: Peon AI`; Push NUR `fork`, nie `origin`, nie main.
- Zero neue Runtime-/Testlaufzeit-Dependencies; Asciidoctor NUR dev-time (Goldens committet). Test-MANIFEST darf Require-Bundle-Ergänzungen auf schon vorhandene Plattform-Bundles (gson via lsp4j.jsonrpc) — ok.
- Docs schreibt nur ich; Dev liefert Deltas als Report.