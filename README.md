# PaperOtter

Android-App zum Scannen von Dokumenten. Die Scans werden als durchsuchbare PDFs automatisch in **Google Drive** und/oder auf einem **NAS** abgelegt.

Privates Hobbyprojekt, ohne Gewähr. Bis Version 1.20 hieß die App „PaperNest“; interne Kennungen wie `de.papernest.drive` und der Ordner `.papernest` sind deshalb geblieben.

**Download:** [neueste Version](https://github.com/marzi24/PaperOtter/releases/latest)

- Kantenerkennung mit DocQuadNet-256 aus [MakeACopy](https://github.com/egdels/makeacopy) (Apache 2.0), ausgeführt mit NCNN wie in MakeACopy
- Texterkennung offline auf dem Handy mit Tesseract (Deutsch + Englisch), durchsuchbares PDF
- Vorschläge für Datum, Absender, Betreff, Betrag, Kategorie und Dokumenttyp
- Eigenes Ablage-Profil: Ordnerbaum aus Drive/NAS einlesen, Regeln „Wenn …, dann …“, Absender-Kurznamen, Namensschema für Dateien, Export/Import
- Profile (Personen), Upload-Warteschlange, automatische Unterordner pro Jahr/Person

Einrichtung (Google Cloud Console, Build in Android Studio): siehe **[ANLEITUNG.md](ANLEITUNG.md)**.

Lizenzhinweise: [NOTICE](NOTICE)
