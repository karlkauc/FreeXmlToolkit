# Film in FilmCraft bearbeiten

1. Alle Teile (`….z01`, `….z02`, … und `….zip`) in **einen** Ordner legen und die `.zip` mit 7-Zip oder WinRAR
   entpacken. Den entpackten Ordner nicht umsortieren: Das Projekt findet seine Dateien über ihre Lage darin.
2. In FilmCraft (getestet mit 0.21.1) *File ▸ Open Project…* wählen und die `.fcproj`-Datei öffnen. Darin sind
   Zeitleiste, Marker und Untertitel fertig angelegt.
3. Fertigen Film ausgeben: *File ▸ Export ▸ Media…*, Format H.264, 1920 × 1080, 30 Bilder/s.

Fehlt die `.fcproj`-Datei oder ist es ein anderes Schnittprogramm: ein neues Projekt anlegen, mit *File ▸ Import…*
die `.xml`-Datei holen (der Film erscheint als Sequenz) und danach ebenso die `.srt`-Datei mit den Untertiteln.

| Spur | Inhalt |
|------|--------|
| V1 | Vorspann, Titelkarte, Aufnahme (an den Szenen geschnitten), Schlusskarte, Abspann |
| A1 | Sprache, ein Clip je Szene |
| A2 | Musik von Vorspann und Abspann |
| A3 | Musikschleife unter der Sprache, mit Lautstärkepunkten |

- Die Marker sind die Kapitel des Films.
- Die Vorschau blendet die Untertitel ein. In der Ausgabe stehen sie nicht im Bild und nicht
  als Spur in der MP4; sie liegen daneben als `.srt`.
- Beim Kürzen Bild **und** Sprache einer Szene schneiden; sie liegen auf getrennten Spuren und sind nicht verknüpft.
- Das Bild ist das des fertigen Films, ohne erneutes Komprimieren. Zoom, Klickringe und Tasten gehören dazu.
- Werden Szenen verschoben, passen Untertitel und Kapitelzeiten nicht mehr. Untertitel gibt FilmCraft über
  *File ▸ Export ▸ Captions…* neu aus, die Marker über *Markers ▸ Export Markers as CSV…*.
