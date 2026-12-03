## Barkeep 1.17.3 – Flaschenfotos laden zuverlässig

**Deutsch**
- **Weiße Bilder in „Welches Produkt genau?“ behoben:** Wikimedia Commons hat viele gleichzeitige Bildanfragen der App mit „überlastet“ (HTTP 503/429) abgewiesen, und nach einem einzigen Wiederholversuch blieb die Kachel einfach weiß. Barkeep lädt jetzt höchstens zwei Bilder gleichzeitig pro Server, wiederholt bei überlasteten Servern bis zu dreimal mit wachsenden Pausen und fragt kleinere Vorschaubilder in einer Standardgröße an, die Wikimedia schneller liefert.
- Während ein Bild lädt, dreht sich ein Ladekreis statt einer leeren weißen Fläche. Klappt es trotzdem nicht, versucht Barkeep es kurz darauf noch einmal von selbst; danach zeigt die Kachel ein Wiederholen-Symbol zum Antippen.

**English**
- Fixed white tiles in the bottle picture search: Wikimedia rejected bursts of parallel thumbnail requests with HTTP 503/429. Pictures now load at most two at a time per host, retry up to three times with growing pauses (respecting Retry-After), and use a standard 330 px thumbnail size. Tiles show a spinner while loading and a tap-to-retry symbol if a picture still fails.
