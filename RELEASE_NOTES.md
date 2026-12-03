## Barkeep 1.17.1 – Bildersuche robuster

**Deutsch**
- **„Bildersuche nicht erreichbar“ behoben:** Wikimedia Commons verlangt einen eindeutigen App-Namen mit Version und bremst sonst Geräte aus, die sich eine IP-Adresse teilen (z. B. Starlink oder Mobilfunk). Barkeep meldet sich jetzt korrekt an und versucht es bei „zu viele Anfragen“ oder überlasteten Servern automatisch nach kurzer Pause noch einmal. Das gilt auch für Open Food Facts, das häufig mit 503 antwortet.
- **Bessere Treffer:** Die Suche schickt nur noch ein Wort für die Art des Getränks mit (z. B. „whiskey“). Die bisherige Oder-Liste hat Wikimedia nicht verstanden.
- Falls die Suche trotzdem scheitert, steht der genaue Grund unter der Meldung (z. B. „Wikimedia: HTTP 429“).

**English**
- Fixed “picture search not reachable”: proper app identification for Wikimedia (which throttles shared IPs such as Starlink or mobile carriers), automatic retries on 429/5xx for Wikimedia and Open Food Facts, a cleaner search query, and the exact reason shown if it still fails.
