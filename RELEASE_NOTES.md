## Barkeep 1.17.2 – Flaschenfotos werden wieder angezeigt

**Deutsch**
- **Weiße Bilder behoben:** Wikimedia Commons sperrt Bild-Downloads, die sich nur mit der Standardkennung der Bildbibliothek melden („okhttp“, Antwort HTTP 403). Barkeep lädt alle Bilder jetzt mit eigener App-Kennung und versucht es bei kurzzeitig überlasteten Servern einmal erneut. Die Fotos in „Welches Produkt genau?“ erscheinen dadurch wieder, und auch das automatische Freistellen klappt mit Commons-Fotos.

**English**
- Fixed blank (white) photos in the bottle picture search: Wikimedia blocks the image library's default User-Agent with HTTP 403. All pictures are now loaded with Barkeep's own User-Agent, with one retry on 429/503.
