## Barkeep 1.11.2 – Echte Produktbilder, freigestellt

**1.11.2:** Einstellungen → Bilder → „Bilder neu suchen“. Fehlgeschlagene Suchen (kein Internet, Freistell-Modul noch nicht geladen) werden nicht mehr als „nichts gefunden“ gespeichert, sondern beim nächsten Anzeigen erneut versucht. / “Search pictures again” in Settings; failed searches are retried instead of being stored as “nothing found”.

**1.11.1:** „Speichern“ steht in den Flaschen-Dialogen jetzt oben – auch bei langer Bildauswahl immer erreichbar. / Save button moved to the top of the bottle dialogs.

**Deutsch**
- **Echte Bilder statt Symbole:** Für Flaschen und Zutaten sucht Barkeep jetzt echte Produktfotos und **stellt sie direkt auf dem Handy frei** (Google ML Kit, offline, ohne Schlüssel) – sie liegen dann wie die TheCocktailDB-Freisteller ohne Hintergrund auf den Glas-Kacheln.
- **Flaschen:** nur Treffer mit passender Marke **und** passender Zutatenart (kein „erstbestes Ergebnis“). Selbst gewählte Produktfotos werden ebenfalls freigestellt.
- **Zutaten ohne Marke** (z. B. Waldmeistersirup, Rhabarber, Limette): typisches Produktfoto bzw. bei Obst & Kräutern das Wikipedia-Foto – freigestellt.
- Fertige Freisteller von TheCocktailDB haben weiter Vorrang; 3D-Symbole nur noch, wenn wirklich nichts Passendes gefunden wird.
- Die Suche läuft im Hintergrund nacheinander (Open Food Facts erlaubt nur wenige Anfragen pro Minute) und wird gespeichert.

**English**
- Real product pictures with the background removed on the device (ML Kit) for bottles (brand + kind must match) and unbranded ingredients (product photo or Wikipedia photo); TheCocktailDB cut-outs still preferred, emoji only as last resort
