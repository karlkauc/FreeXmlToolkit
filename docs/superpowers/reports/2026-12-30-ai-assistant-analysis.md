# KI in FreeXmlToolkit: Analyse und Potenzial

Stand: 30. Dezember 2026

## Kurzfassung

Die KI-Hilfe hat das richtige Konzept: Die KI schlägt vor, FreeXmlToolkit prüft nach. Dieses Versprechen hält aber nicht immer. „Mit KI beheben“ meldet in drei Situationen „Geprüft“, obwohl gar nicht geprüft wurde.

- **Zuerst reparieren:** die Prüfung von Korrekturen, die Datenstufe „Nur Schema“ und abgeschnittene Antworten. Das sind kleine, klar abgegrenzte Änderungen.
- **Dann den Kontext verbessern:** Die Aktionen in der App nutzen weder den Text der Schematron-Regel noch das vorhandene FundsXML-Wissen.
- **Dann ausbauen:** Den größten Nutzen versprechen KI-Hilfen bei Sammelkorrekturen, Fehlern in XSLT und Schematron sowie Schematron-Regeln aus Fachtexten. In allen drei Fällen kann die App das Ergebnis selbst prüfen.
- **Vorerst zurückstellen:** den Agenten-Modus mit Chat (Phase 3). Er würde auf derselben fehlerhaften Prüfung aufbauen.

Grundlage ist Version 3.13.0, Commit `5ae4d17` vom 29. Dezember 2026.

## Was heute vorhanden ist

In der App gibt es vier KI-Aktionen an drei Stellen. Dazu kommt ein MCP-Server für externe Agenten wie Claude Code.

| Baustein | Was er tut | Was die App prüft |
| --- | --- | --- |
| Problem erklären (Problemliste, Validierung) | Erklärt eine Meldung in wenigen Sätzen | Nichts, als ungeprüft gekennzeichnet |
| Problem beheben (Problemliste, Validierung) | Schlägt die kleinste Änderung vor | Kopie wird erneut validiert |
| Frage zu XPath oder XQuery (Query Console) | Schreibt oder verfeinert eine Abfrage | Kompiliert und läuft, bei leerem Ergebnis auch die Elementnamen |
| Stylesheet erzeugen (Transform-Panel) | Schreibt oder überarbeitet XSLT | Kompiliert, läuft, Ausgabe wohlgeformt oder gültig |
| MCP-Server (`fxt-cli mcp`) | 11 Werkzeuge plus 8 für FundsXML | Der Agent prüft damit seine eigene Arbeit |

Gut gelöst sind die freie Wahl des Anbieters samt lokaler Modelle, die Vorschau vor dem Senden, die Sperre per Richtlinie und das Anwenden als ein Rückgängig-Schritt. Das sollte so bleiben.

## Zuerst beheben

Sechs Fehler betreffen Verlässlichkeit, Datenschutz oder Kosten. Der erste ist der wichtigste.

### „Geprüft“ ohne Prüfung

Die App validiert die korrigierte Kopie und sucht darin die alte Meldung. Fehlt sie dort, gilt der Vorschlag als geprüft, auch wenn die Validierung gar nicht lief oder solche Meldungen nie liefert (`ProblemFixVerifier`, Zeilen 124 und 156). Das passiert in drei Fällen:

- **Fehler in XSLT-, Schematron- oder XProc-Dateien:** Die Validierung kennt diese Meldungen nicht, also fehlen sie danach immer. Im Test galt eine Änderung als geprüft, die den Kompilierfehler nicht einmal berührte.
- **Schematron in einem anderen Ordner:** Liegt die Regeldatei außerhalb der Ordner von Dokument, Schema und Projekt, wird der Zugriff verweigert.
- **Validierung dauert länger als 30 Sekunden:** Der Abbruch zählt als fehlerfrei.

**Behebung:** Die alte Meldung muss vor der Korrektur nachweisbar sein, sonst lautet das Ergebnis „nicht geprüft“. Ein fehlgeschlagener Werkzeugaufruf darf nie als bestanden zählen. Der Ordner der Schematron-Datei gehört zu den erlaubten Ordnern.

### Weitere Fehler

| Befund | Folge | Behebung |
| --- | --- | --- |
| Dieselbe Meldung steht in mehreren Zeilen, oder es gibt mehr als 200 Meldungen | Richtige Korrekturen werden abgelehnt, bis zu drei Reparaturrunden laufen umsonst | Anzahl und Position vergleichen, intern ohne Obergrenze zählen |
| „Nur Schema“ sendet bei Abfragen und Stylesheets trotzdem die Gliederung des Dokuments (`ContextBuilder`, Zeilen 105 und 216) | Elementpfade, Anzahlen, Dateigröße und der Schemapfad samt möglichem Benutzernamen gehen an entfernte Anbieter. Werte werden nicht gesendet. | Auf dieser Stufe die Gliederung des Schemas senden, vom Schemapfad nur den Dateinamen |
| Eine Antwort bricht am Längenlimit ab (Standard 8.192 Token) | Die App meldet dem Modell „kein Codeblock“ und fragt noch dreimal. Lange Stylesheets gelingen so nie. | Abbruchgrund auswerten, sofort stoppen und das Limit nennen |
| „Mit KI beheben“ erscheint auch bei JSON, YAML, CSV, HTML und Markdown | Die Korrektur arbeitet mit XPath und kann dort nicht gelingen | Menüpunkt ausblenden oder eine eigene Korrektur für Textformate bauen |
| Einzeiliges XML auf Stufe „Ausschnitte“ | „Die Zeilen rundherum“ sind das ganze Dokument. Im Test gingen 24.403 Zeichen vollständig hinaus, obwohl die Dokumentation das ausschließt. Größere Dateien verlieren den Auszug ganz. | Zeichenfenster um die Fehlerspalte statt ganzer Zeilen |

## Bestehende Aktionen verbessern

Der größte Hebel ist besserer Kontext. Das FundsXML-Wissen liegt schon in der App, wird aber nur dem MCP-Server angeboten. Laut Projektdokumentation beantwortete ein Agent damit 45 von 45 Fragen richtig, ohne die Werkzeuge 14.

| Verbesserung | Warum | Aufwand |
| --- | --- | --- |
| FundsXML-Wissen in den App-Aktionen nutzen | Feldbedeutung, Codes und Pfade kommen aus dem Wissenspaket statt aus Vermutungen des Modells | Mittel |
| Schematron-Regel mitsenden (Kontext, Variablen, Meldungstext aus der `.sch`-Datei) | Bei entfernten Anbietern wird der Meldungstext standardmäßig zurückgehalten. Das Modell sieht dann nur Pfad und Testausdruck. | Klein |
| Sprache der Oberfläche an das Modell geben | Die Anweisungen sind englisch und nennen keine Antwortsprache. Erklärungen kommen daher vermutlich auf Englisch. | Klein |
| Deutsche Fragen auf Elementnamen abbilden | Ab 200 Pfaden wählt die App nach wörtlicher Übereinstimmung aus. „Währungen“ fand `Currency` im Test nicht. Die FundsXML-Suche kennt deutsche Synonyme bereits. | Mittel |
| Strukturvergleich beim Stylesheet als echte Prüfung | Ohne Zielschema gilt jede wohlgeformte Ausgabe als geprüft. Abweichungen vom Muster sind nur ein Hinweis. | Mittel |
| Kontextgröße je Anbieter einstellbar machen | Heute gelten 48.000 Zeichen für alle, passend für kleine lokale Modelle. Wird es eng, entfällt ausgerechnet der Auszug um den Fehler zuerst. | Klein |
| Korrekturen über Werkzeugaufruf oder JSON-Schema anfordern | Weniger Runden wegen Formatfehlern. Beide Anbieterklassen können Werkzeuge schon, die Aktionen übergeben aber keine. | Mittel |
| Tokenverbrauch anzeigen, bei Überlastung automatisch warten | Die Werte werden vom Anbieter gelesen, aber nicht verwendet | Klein |
| Prompt-Caching bei Anthropic | Jede Reparaturrunde sendet denselben Kontext erneut | Klein |

### Messbar machen

Das Evaluationsset hat 23 Fälle mit Dokumenten unter 1.000 Zeichen, alle auf Englisch und auf Stufe „Ausschnitte“. Es fehlen eine echte FundsXML-Datei, deutsche Fragen und die Stufe „Nur Schema“, also der Standard für entfernte Anbieter. Ohne diese Fälle lässt sich nicht belegen, ob eine Änderung am Kontext hilft.

## Neue Einsatzbereiche

KI lohnt sich dort, wo Menschen heute lange formulieren und die App das Ergebnis selbst prüfen kann. Nutzen und Aufwand sind aus dem Code geschätzt, sortiert ist nach Nutzen.

| Bereich | Was die KI übernimmt | Womit die App prüft | Nutzen | Aufwand |
| --- | --- | --- | --- | --- |
| Fehler in XSLT und Schematron | Korrektur direkt aus der Problemliste | Vorhandene Live-Prüfung vor und nach der Änderung | Hoch | Klein |
| Sammelkorrektur | Eine Korrektur für eine ganze Problemgruppe (Gruppierung nach Regel oder Wertpapier gibt es schon) | Validierung des ganzen Dokuments, Liste aller Änderungen | Hoch | Mittel |
| Schematron aus Fachtext | „Summe der Gewichte muss 100 % sein“ wird zur Regel, auf Wunsch mit Quick Fix | Regel kompiliert, schlägt beim schlechten Beispiel an und beim guten nicht | Hoch | Mittel |
| Excel oder CSV auf FundsXML abbilden | Schlägt je Spalte das Zielfeld vor und erzeugt das Stylesheet | XSD-Validierung, Feldzuordnung aus dem Wissenspaket | Hoch | Groß |
| Wechsel der Schemaversion | Stylesheet von FundsXML-Version A nach B | Änderungsliste je Version, Validierung eines Beispielordners | Hoch | Groß |
| XSpec-Tests | Tests für ein bestehendes Stylesheet | Testlauf, Abdeckung aus dem Debugger | Mittel | Mittel |
| Berichte zusammenfassen | Text zu Ordnervalidierung oder den 64 FundsXML-Datenprüfungen, etwa als Rückmeldung an den Datenlieferanten | Zahlen kommen aus der App, der Text bleibt als ungeprüft markiert | Mittel | Klein |
| Suche in Dateien und Large File Viewer | Aus einer Frage wird der XPath-Filter | Ausdruck kompiliert, Trefferzahl sichtbar | Mittel | Klein bis mittel |
| Schemadokumentation | Entwürfe für undokumentierte Komponenten, die Liste liefert die Qualitätsprüfung | Nur durch Menschen, Freigabe je Eintrag | Mittel | Mittel |
| Testdatenprofile | Füllt die Regeltabelle aus einer Beschreibung | Erzeugte Dateien sind schemagültig | Mittel | Mittel |
| JSONPath in der Query Console | Abfrage aus einer Frage, heute nur für XML möglich | Ausdruck läuft auf dem Dokument | Niedrig | Klein |

## Wo KI nichts bringt

Hier ist die vorhandene Logik schneller und zuverlässiger:

- Auto-Vervollständigung aus dem Schema
- Prüfziffern und Abfragen zu ISIN, LEI und MIC
- Strukturvergleich, Zusammenführen und Formatumwandlung
- Signatur und Verschlüsselung
- Schematron Quick Fixes, wenn die Regel schon eine Korrektur mitbringt

Ein freier Chat ohne Prüfung würde genau das aufgeben, was FreeXmlToolkit von einem allgemeinen Assistenten unterscheidet.

## Empfohlene Reihenfolge

1. **Prüfung reparieren.** Für jeden der drei Fälle zuerst einen fehlschlagenden Test schreiben, dann beheben. Dabei auch mehrfache Meldungen und die 200er-Grenze lösen.
2. **Datenstufe „Nur Schema“ angleichen.** Das ist eine Zusage an Nutzer und Administratoren und sollte in dasselbe Release.
3. **Kleine Korrekturen:** Längenlimit, Menüpunkt bei Textformaten, Zeichenfenster bei einzeiligem XML.
4. **Evaluationsset erweitern**, bevor sich am Kontext etwas ändert.
5. **Kontext verbessern:** Schematron-Regel, Sprache, FundsXML-Wissen.
6. **Erste neue Aktionen:** Fehler in XSLT und Schematron, dann Sammelkorrektur, dann Schematron aus Fachtext.
7. **Danach neu bewerten:** Feldabbildung, Versionswechsel und Agenten-Modus.

## Wie geprüft wurde

- **Ausgeführt:** Die echten Klassen für Prüfung, Reparaturschleife und Kontextaufbau liefen in einem kleinen Testprogramm. Validator, XPath-Suche und Schemamodell waren dabei Ersatzklassen, weil Maven Central hier gesperrt ist. Ein richtiger Fix wurde angenommen, ein falscher abgelehnt. Danach zeigten sich die Fehler wie beschrieben.
- **Nur gelesen:** das Verhalten bei Schematron- und XProc-Dateien, bei JSON, YAML, CSV, HTML und Markdown sowie alle Verbesserungen ohne den Hinweis „im Test“.
- **Nicht geprüft:** der vollständige Build, die laufende Oberfläche und die Antwortqualität eines echten Modells.
