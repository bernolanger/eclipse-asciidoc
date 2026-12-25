= Session-Stand (Jon/PO)

Stand: 2026-12-25 · Branch `feature/syntax-coverage` (von main, Commits e8ced47 + 80add7e: Docs).

== Stand

* SOLL abgenommen & committet: `docs/syntax-coverage.md` (R-LC-1…8, UC-LC-1…10, ❌), `docs/syntax-coverage-architecture.md` (SharedParser/BlockTree, Substitutions-Pipeline, 3-Schichten-Teststrategie, Coverage-Matrix, Inkremente 1–6), `docs/open-points.md` leer, `docs/index.md` angelegt.
* **Plan liegt in `peon-plan/active-plan.md` (Plan-Agent) — von mir NOCH NICHT abgenommen.** Inkrement 1 detailhaft: Fixture-Paare `fixtures/<name>.adoc` + `.expected.html` als Charakterisierungs-Baseline des aktuellen Renderers (inkl. dokumentiertem Skip von standalone "+"), `FixtureDiffTest` mit expliziter Fixture-Liste + `@ParameterizedTest` (kein Classpath-Scanning, Tycho/OSGi), `FuzzRobustnessTest` deterministischer Seed + Mutationen + `@Timeout`, Marker R-LC-8 / UC-LC-10-Teil, null Verhaltensänderung, nur Test-Bundle. Inkremente 2–6 als Knappschaft.
* Plan-Agent-Fragen, meine Entscheidungen: **Q2 Coverage-Matrix** → ich (Jon) pflege sie; kein Agent schreibt Docs; Dev meldet nur Deltas im Build-Report. **Q1 Fixture-Layout** → Inc 1 flach `fixtures/`, `fixtures/tck/` für Inc 6 reserviert; Dev darf entscheiden.
* User "ok" (13:31) = weitermachen.

== Nächste Schritte

1. `planRead` → Plan abnehmen (gegen Docs prüfen: Fixture-Baseline darf das "+"-Skip nur charakterisieren, nicht festzuschreiben wie ein Soll), Q1/Q2-Antworten einarbeiten.
2. Inkrement 1 per `buildWithDev` freigeben (nur Inc 1!), dann grünen Build verifizieren (JAVA_HOME!).
3. So weiter bis Inc 6; Review (`reviewPlanAgent`) erst nach Fertigstellung des Slices, dann ❌→✅-Flip + `planImplemented`.

== Fallstricke

- Build: `JAVA_HOME=/home/bul/prg/java-25` zwingend (Default Java 21 → "Unknown OSGi execution environment: JavaSE-25"). Tycho-Builds sind langsam.
- Nie anfassen/committen: `PLAN.md` (Maintainer), `parser-refactoring-plan.md` + `test.adoc` (untracked, User: ignorieren, nicht referenzieren, nicht veröffentlichen — Docs verlinken sie nicht mehr).
- Git: Backup-Push NUR Remote `fork` (GitHub bernolanger), nie `origin` (Upstream vogellacompany), nie main. Commit-Trailer `Assisted-by: Peon AI`.
- Zwei Parser-Welten driften (`AsciidocHtmlRenderer` ~887 Z. Regex+Sentinels, `AsciidocDocumentModel` eigene Patterns) — Kern von Inc 2–4.
- TCK `asciidoc-tck` (Eclipse) ist Alpha: keine Tests für Quotes/Passthroughs/Macros; ASG-Schema `eclipse/asciidoc-lang` `asg/schema.json`; Harness Node ≥25.8 (nur optional CI). Oracle-Goldens: Dev-Zeit-Skript (Asciidoctor.js/Ruby), committet, JUnit diff't offline. Korpus: asciidoctor-doctest (MIT) + Bug-Fixtures.
- Zero neue Runtime-/Testlaufzeit-Dependencies (Require-Bundle: lsp4j, lsp4j.jsonrpc, plantuml.mit).