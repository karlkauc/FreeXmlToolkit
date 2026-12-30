# KI-Hilfe, Etappe 2: Vergleich vorher und nachher

Stand: 30. Dezember 2026. Plan: `docs/superpowers/plans/2026-12-30-ai-stage-2-evaluation-context.md`.

## Kurzfassung

- Die Anfragen enthalten deutlich mehr von dem, was eine Lösung braucht. Den größten Teil bringt das
  FundsXML-Wissenspaket.
- Ein kleines lokales Modell antwortet damit etwas öfter richtig: 8 statt 3 von 32 ersten Antworten. Ohne
  Wissenspaket sind es 4 von 32, das ist kein messbarer Unterschied.
- Ein größeres Modell wurde nicht gemessen.

## Was in der Anfrage steht (ohne Modell)

Jeder Fall nennt die Pfade und Regeltexte, die seine Lösung braucht. `EvalContextTest` zählt, wie viele davon in der
Anfrage stehen, über alle drei Datenstufen.

| Stand | Gefunden |
|---|---|
| Vorher | 41 von 87 |
| Mit dem Text der Schematron-Regel | 53 von 87 |
| Zusätzlich mit Wissenspaket 4.2.9 | 77 von 93 |

Zwei Dinge schränken den Vergleich der letzten Zeile ein: Mit dem Fall `e01` kamen sechs Angaben dazu, und seit diesem
Schritt zählt auch ein Name, der nur als Unterelement in der Zeile seines Elternelements steht.

Die 16 übrigen Lücken stehen in `src/test/resources/ai/evals/context-gaps-knowledge.txt`. Beispiel: Das Paket kennt
„Quellensteuer“ nur als „Quest“ und findet `WithholdingTaxValue` deshalb nicht. Solche Wörter gehören in die
Synonymliste von `fundsxml/knowledge`, nicht in die Anwendung.

## Antworten eines kleinen Modells

`qwen2.5-coder:3b` über Ollama, nur CPU, Kontextfenster 20.480 Token, Datenstufe Auszüge, deutsche Fälle.

**Erste Antwort, je acht Versuche.** Gezählt ist das richtige Ergebnis, ohne Reparaturrunden:

| Fall | Vorher | Regeltext und Sprache | Zusätzlich Wissenspaket |
|---|---|---|---|
| g02, Nettofondsvermögen (XPath) | 0 | 1 | 3 |
| g04, Verwahrstelle (XPath) | 3 | 3 | 3 |
| f06, Gewicht einer Position (Schematron-Korrektur) | 0 | 0 | 2 |
| f07, Ausgabepreis (Schematron-Korrektur) | 0 | 0 | 0 |
| Zusammen, von 32 | 3 | 4 | 8 |

**Ganzer Ablauf mit bis zu drei Reparaturrunden, je ein Versuch, acht Fälle:** vorher 1 richtig (f06), nachher 2 (g02,
g04). Die Wiederholung oben zeigt, dass einzelne Versuche wenig aussagen: Das Modell antwortet jedes Mal anders.

**Sprache:** Die Erklärung zu `e01` kam mit der neuen Vorgabe auf Deutsch, ohne sie auf Englisch (je ein Versuch).

## Was daraus folgt

- Der Regeltext allein half diesem Modell bei den zwei Schematron-Fällen nicht messbar. Bei f07 findet es meist schon die
  Stelle im Dokument nicht.
- „Geprüft“ heißt bei einer Abfrage weiterhin nur, dass sie läuft. Bei g02 und g04 galten auch falsche Abfragen als
  geprüft, oft mit leerem Ergebnis.
- Kein falscher Korrekturvorschlag wurde als geprüft angeboten.

## Nicht gemessen

- größere lokale Modelle und gehostete Modelle
- die Stufen „Nur Schema“ und „Struktur“ mit einem Modell
- Stylesheets mit einem Modell
