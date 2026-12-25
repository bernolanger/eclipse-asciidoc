= Open Points

Genau ein Status je Punkt: ❓ offen · ⏳ selbst entschieden, Rückversicherung steht aus · 🔒 geklärt.

Erledigte Entscheidungen stehen im Feature- bzw. Architektur-Doc:
Footnotes in Headings = Plain-Text, vertagt (R-LC-5) · standalone `+` = literaler Text (R-LC-6) ·
TCK-Vergleich in-process (Architektur, Test-Strategie) · Replacements als Unicode-Zeichen (R-LC-4) ·
Infinite-Loop einrückte `[foo]`-Zeile = gefixt + fixture-abgesichert (d98747a, R-LC-8).

* ⏳ **Inc-3-Rand-Deltas (Deklaration des Dev, nicht authorisiert — PO-Sichtung offen):** Inline-/eingerrückte Anker (`Siehe [[x]]`) werden nicht mehr gesammelt · `|====` keine Tabelle mehr · Block-Closing verlangt exakten Delimiter-Längen-Match (`------` schließt `----` nicht) · Attribut-Namen nur `[A-Za-z0-9_]`-Start · `[[a]] and [[b]]` → Paragraph · `//// foo` schließt Kommentar. Herleitung: Inc 3 war als verhaltensneutral geplant; kein Test deckt die Fälle ab. PO-Sichtung: exakter Delimiter-Match ist SPEC-KONFORM (verifiziert: docs.asciidoctor.org/asciidoc/latest/blocks/delimited/ + Asciidoctor reader.rb exakter String-Gleichheitscheck); Anker-nur-zeilenanfangs ebenfalls spec-konform; `|====` und `//// foo` spec-geprüft plausibel. Annahme: User bestätigt die Deltas als Spec-Näherung; bei Ablehnung individuelle Korrekturen.
* ⏳ **Cross-Line-Quote-Spans strukturell unmöglich** (TCK-Fall `constrained-multiple-lines`, @Disabled): Tokenisierung ist zeilenweise; Fix = Inline-Substitution auf Paragraphenebene. Annahme: Backlog-Kandidat für einen Folgeslice (Architektur-Änderung), nicht in diesem Slice; User-Bestätigung offen.
* ❓ **KNOWN_DELTAS Oracle (13, Reason-Texts in OracleGoldenTest.java):** namentlich List-Attachment/Continuation (unser Parser endet Listen an Blank-Zeilen, Oracle bindet in Items), verse-Block, icon:-Macro, indented-literal, pass-subs-Approximation (escape-first statt per-Sub), `[*]`-Checkbox. Diese weichen vom Asciidoctor-Oracle ab, ohne gegen docs/syntax-coverage.md zu verstoßen — User-Entscheidung nötig: als backlog-Folgeslice annehmen (speziell List-Attachment affecting R-LC-6-Tiefe) oder bewusst acceptieren.