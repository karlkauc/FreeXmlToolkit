# KI-Hilfe, Etappe 3: Messung der drei neuen Aktionen

Stand: 31. Dezember 2026. Pläne: `docs/superpowers/plans/2026-12-30-ai-stage-3-*.md`.

## Kurzfassung

- Das kleine Modell `qwen2.5-coder:3b` löst keinen der zwölf Fälle. Für diese Aktionen ist es zu klein.
- `qwen3:8b` löst den gemessenen Schematron-Fall im ersten Versuch, den XSLT-Fall nicht. Der Regel-Fall wurde nicht fertig.
- Die Prüfung hat elf der zwölf falschen Ergebnisse des kleinen Modells abgelehnt. Eines galt als geprüft, ohne der
  erwarteten Korrektur zu entsprechen.

## Aufbau

Lokale Modelle über Ollama, nur CPU, Datenstufe Auszüge, bis zu drei Reparaturrunden, je Fall ein Durchlauf. Die Fälle
stehen in `src/test/resources/ai/evals/cases.json`. Einzelne Durchläufe sagen wenig: Ein Modell antwortet jedes Mal anders.

## Ergebnisse

| Fälle | Aktion | `qwen2.5-coder:3b` | `qwen3:8b` |
|---|---|---|---|
| c01 bis c04 | Fehler in XSLT | 0 von 4 | c01: nicht gelöst |
| c05, c06 | Fehler in Schematron | 0 von 2, c05 „geprüft“, aber nicht wie erwartet | c05: richtig, erster Versuch |
| m01 bis m03 | Sammelkorrektur | 0 von 3 | nicht gemessen |
| r01 bis r03 | Schematron-Regel aus Beschreibung | 0 von 3 | r01: nach 35 Minuten abgebrochen |

`qwen3:8b` brauchte ohne Grafikkarte zwei bis zehn Minuten je Antwort.

## Woran es scheitert

- **XSLT:** Meist trifft der Pfad im Vorschlag keine Stelle im Stylesheet, oft wegen fehlender oder falscher
  Namensraum-Präfixe. Die Anfrage nennt den Pfad der Fehlerstelle bereits.
- **Sammelkorrektur:** falsche Pfade und Antworten ohne den verlangten JSON-Block.
- **Regeln:** nicht deklarierte Präfixe, Funktionen, die es nicht gibt, und eine Regel, die auch das richtige Dokument
  meldet.

## Der Fall c05

Das kleine Modell änderte die richtige Stelle, die Prüfung meldete keinen Fehler mehr, der Ausdruck war aber nicht der
erwartete. Der Wortlaut wurde nicht aufgezeichnet. In drei weiteren Versuchen kam ein solcher Vorschlag nicht wieder, alle
drei wurden abgelehnt.

„Geprüft“ heißt bei einer Codekorrektur: Der Fehler ist weg, kein neuer kam dazu, nichts wurde gelöscht und keine
Prüfbedingung wurde konstant. Ob der neue Ausdruck das Gemeinte ausdrückt, kann keine dieser Prüfungen feststellen. Das
muss der Mensch vor dem Übernehmen ansehen.

## Nicht gemessen

- gehostete Modelle und lokale Modelle über 8 Milliarden Parametern
- `qwen3:8b` bei der Sammelkorrektur und bei den übrigen Fällen
