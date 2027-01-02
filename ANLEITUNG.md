# PaperOtter – Anleitung

PaperOtter scannt Dokumente, erkennt den Text und legt sie als durchsuchbare PDFs in **Google Drive** und/oder auf deinem **NAS** ab. Bis Version 1.20 hieß die App „PaperNest“. Interne Namen wie `de.papernest.drive` und `.papernest` sind geblieben, damit Updates und vorhandene Archive weiter funktionieren.

Die App kann:

- Dokumente mit der Kamera scannen. Der Dokumentrahmen wird live erkannt, mit dem Modell DocQuadNet-256 und dem Java-Code aus **MakeACopy**.
- Die Ecken an den Papierkanten nachjustieren (Edge-Snapping aus MakeACopy). Danach kannst du sie mit Lupe von Hand verschieben, drehen oder die ganze Seite nehmen.
- Mehrere Seiten zu einem PDF zusammenfassen.
- Text direkt auf dem Handy mit **Tesseract** erkennen (offline, Open Source, Deutsch und Englisch). Das PDF ist dadurch **durchsuchbar**, auch in Google Drive.
- Datum, Absender, Betreff, Betrag, Rechnungsnummer, Kundennummer, Fälligkeit, Kategorie (00 Eingang bis 11 Sonstiges), Dokumenttyp und Profil vorschlagen.
- Mit zwei Profilen plus „Haushalt“ arbeiten und Betreffs merken.
- Bilder und PDFs über **Teilen** aus anderen Apps oder über **Importieren** übernehmen.
- Eine Upload-Warteschlange führen: Scans warten auf dem Handy und werden automatisch hochgeladen, sobald Internet da ist (mobil oder WLAN, einstellbar).
- Ein Geräteprotokoll für die Fehlersuche schreiben.

**Ablage in Google Drive:** `Zielordner / Profil / Kategorie [/ Kurs] / 2026-12-12 Stadtwerke Stromrechnung.pdf`, gesteuert über dieselbe `Archiv.json` wie beim alten PaperNest (siehe „Archiv-Konfiguration“)

Wenn du nichts anderes wählst, ist der Zielordner `Meine Ablage/PaperOtter`. Die Angaben (Absender, Betrag usw.) stehen außerdem in der Dateibeschreibung in Drive.

---

## Überblick: Was du einmalig machen musst

1. *(Nur wenn du selbst bauen willst)* Android Studio installieren
2. Den SHA-1-Fingerabdruck aus den Release-Notizen notieren
3. In der Google Cloud Console ein Projekt anlegen, damit die App auf Drive zugreifen darf
4. APK von GitHub aufs Handy laden und installieren
5. In der App mit Google Drive verbinden

Dauer: etwa 20 Minuten.

---

## Schritt 1: Android Studio (optional)

Brauchst du nur, wenn du selbst Code ändern und bauen willst. Die fertige APK baut GitHub automatisch (Schritt 4).

1. Lade **Android Studio** herunter (developer.android.com/studio) und installiere es mit den Standardeinstellungen.
2. Beim ersten Start lädt Android Studio das Android SDK herunter. Das kann etwas dauern.

## Schritt 2: SHA-1-Fingerabdruck

Die App von GitHub ist immer mit demselben Schlüssel signiert. Der Schlüssel liegt nicht im Repository, sondern verschlüsselt im GitHub-Secret `SIGNIER_SCHLUESSEL`. Beim Bauen wird er mit dem Secret `SIGNIER_PASSWORT` entschlüsselt.

Den **SHA-1-Fingerabdruck** dieses Schlüssels findest du in den Notizen des Releases: https://github.com/marzi24/PaperOtter/releases/latest. Diesen Wert trägst du in Schritt 3 ein.

Baust du selbst in Android Studio (Debug-Version), benutzt Android Studio seinen eigenen Debug-Schlüssel. Für diesen Fall legst du in Schritt 3 einen zweiten Android-Client mit dessen SHA-1 an. Den Wert zeigt in Android Studio die Gradle-Aufgabe `signingReport`.

## Schritt 3: Google Cloud Console einrichten

Ohne diesen Schritt kommt beim Verbinden der Fehler **„Code 10“**.

1. Öffne **console.cloud.google.com** und melde dich mit dem Google-Konto an, dessen Drive du nutzen willst.
2. Klicke oben auf die Projektauswahl → **Neues Projekt** → Name `PaperOtter` → **Erstellen**. Wähle das Projekt danach oben aus.
3. **Drive API einschalten:** Menü → **APIs & Dienste → Bibliothek** → nach „Google Drive API“ suchen → **Aktivieren**.
4. **Zustimmungsbildschirm** (heißt jetzt „Google Auth Platform“): Menü → **APIs & Dienste → OAuth-Zustimmungsbildschirm** → **Jetzt starten**.
   - App-Name: `PaperOtter`, Support-E-Mail: deine Adresse
   - Zielgruppe: **Extern**
   - Kontaktdaten: deine Adresse → Richtlinie akzeptieren → **Erstellen**
5. **Testnutzer eintragen:** Links auf **Zielgruppe** → bei „Testnutzer“ auf **Nutzer hinzufügen** → deine Gmail-Adresse eintragen → Speichern.
   - Willst du die App zusammen mit deiner Partnerin nutzen, trag ihre Adresse auch ein.
6. **Android-Client anlegen:** Links auf **Clients** → **Client erstellen**
   - Anwendungstyp: **Android**
   - Name: `PaperOtter Android`
   - Paketname: **`de.papernest.drive`**
   - SHA-1-Zertifikatfingerabdruck: der Wert aus den Release-Notizen (Schritt 2)
   - **Erstellen**. Eine Client-ID musst du nirgends eintragen, Google erkennt die App am Paketnamen und am SHA-1.
7. Warte ungefähr 5 Minuten. Google braucht etwas, bis die Einstellungen aktiv sind.

### Wichtig: Testmodus und Anmeldung

Solange das Projekt im **Testmodus** ist, kann Google etwa **alle 7 Tage** eine neue Anmeldung verlangen. In der App steht dann bei den Dokumenten „Google-Anmeldung erneut nötig“. Dann gehst du auf **Einstellungen → Speicherort & Konten → Mit Google Drive verbinden**, und die wartenden Scans werden hochgeladen.

Wenn dich das stört: Unter **Zielgruppe → App veröffentlichen** stellst du auf „In Produktion“. Bei der Anmeldung zeigt Google dann den Hinweis „Google hat diese App nicht überprüft“. Für deine eigene App tippst du auf **Erweitert → Weiter zu PaperOtter (unsicher)**. Für den privaten Gebrauch ist das in Ordnung.

## Schritt 4: App aufs Handy bringen

**Am einfachsten:** GitHub baut die APK bei jeder Änderung automatisch.

1. Öffne auf dem Handy https://github.com/marzi24/PaperOtter/releases/latest.
2. Lade die Datei `PaperOtter-….apk` herunter.
3. Öffne die Datei und erlaube die Installation aus dieser Quelle (Browser bzw. „Eigene Dateien“). Spätere Updates installierst du genauso, einfach über die vorhandene App drüber. Deine Daten bleiben dabei erhalten.

Hattest du die App schon als „PaperNest“ installiert, wird sie dabei ganz normal aktualisiert.

**Alternativ mit Android Studio:** Schalte am Handy die Entwickleroptionen ein (Telefoninfo → Softwareinformationen → 7× auf **Buildnummer** tippen) und dort **USB-Debugging**. Verbinde das Handy per USB und klicke in Android Studio auf **▶ Run**.

## Schritt 5: In der App einrichten

1. Öffne die App, tippe unten auf **Einstellungen**, dann auf **Speicherort & Konten** und **Mit Google Drive verbinden**. Wähle dein Konto und erlaube den Zugriff.
2. Optional: Unter **Ordner wählen** legst du einen anderen Zielordner in Drive fest.
3. Trag unter **Profile** die Namen ein, zum Beispiel deinen und den deiner Partnerin. Der Name hilft auch bei der automatischen Profilerkennung: Steht er auf dem Brief, wird das Profil vorgeschlagen.
4. Weitere Einstellungen:
   - **Scanqualität:** Kompakt, Ausgewogen oder Hoch
   - **Farbmodus:** Farbe oder Graustufen
   - **Nur über WLAN übertragen** (Standard: aus, es wird auch mobil hochgeladen)
   - **Neue lokale PDFs nach Upload behalten**
   - **Unterordner nach Jahr**

---

## So ist die App aufgebaut (seit 1.20)

Unten gibt es eine Leiste mit drei Bereichen:

- **Start:** Scannen und Importieren. Darunter **Zu erledigen** (wartet auf Übertragung, Fehler,
  in Drive verschwunden, offene Fristen) und **Zuletzt abgelegt** (die letzten 10). Alles andere
  findest du über **Alle Dokumente im Archiv**.
- **Archiv:** alle abgelegten Dokumente mit Suche und Filtern.
- **Einstellungen:** eine Übersicht mit Unterseiten: Speicherort & Konten, Ablage & Ordner, Scan &
  Texterkennung, Übertragung, Fristen & Erinnerungen, Gelerntes, Sicherheit, Hilfe & Diagnose.

Tippst du auf der Startseite ein Dokument an, stehen oben die Knöpfe **Öffnen**, **Teilen** und
**Bearbeiten**. Darunter kommt nur, was gerade wichtig ist (z. B. „Jetzt übertragen“), dann
**Stand & Frist …** (offen/erledigt, Frist, Steuer) und **Mehr …** (Zusammenfügen, Trennen, Löschen).

## Archiv-Konfiguration (wie bei PaperOtter auf dem NAS)

Im Zielordner legt die App denselben Aufbau an wie das alte PaperNest auf dem NAS:

```
Zielordner/
  .papernest/Konfiguration/Archiv.json    Profile, Kategorien, Dokumenttypen
  .papernest/Metadaten/<Dokument-UUID>.json
  [<Profil>/]<Ordner>[/<Unterordner>…][/<Kurs>][/<Person>][/<Jahr>]/<Dateiname nach Schema>.pdf
```

- **Archiv.json** hat dasselbe Format wie im Original: `version`, `id` (UUID des Archivs) sowie `profiles`, `categories` und `types`, jeweils mit `id` (UUID) und `name`. Kategorien können `"course": true` haben (Unterordner „Kurs“, Standard bei 08 Bildung). Dokumenttypen haben `education` und `extra` (Zusatzfelder, z. B. `Rechnungsnummer,Kundennummer,Fälligkeit`).
- **UUIDs statt Namen:** Profil- und Kategorieordner sind in Drive mit ihrer UUID markiert (App-Eigenschaft `papernestId`). Jede PDF trägt die UUID des Dokuments sowie die UUIDs von Profil, Kategorie und Typ. Jede Metadaten-Datei enthält diese UUIDs und den Ablagepfad.
- **Ordnerstruktur anpassen:**
  - Ändert sich ein Name in der Archiv.json (die UUID bleibt), benennt die App den Ordner beim nächsten Upload mit um.
  - Ordner dürfen in Drive verschoben oder umbenannt werden. Die App findet sie über die UUID weiterhin.
  - Neue Kategorien oder Typen trägst du in die Archiv.json ein, mit einer neuen UUID (zum Beispiel von uuidgenerator.net). Die App liest die Datei bei jedem Upload neu.
- **Vom NAS übernehmen:** Kopierst du das alte Archiv samt Ordner `.papernest` in den Zielordner, übernimmt die App die vorhandene Archiv.json. Die vorhandenen Profil- und Kategorieordner werden über den Namen gefunden und mit ihrer UUID markiert.
- **Kopplung:** Wie im Original merkt sich die App die UUID des Archivs. Liegt im Zielordner plötzlich ein anderes Archiv, meldet sie „Das Archiv entspricht nicht dem gekoppelten Archiv.“ Unter Einstellungen → Ablage & Ordner → **Archiv neu koppeln** übernimmst du es bewusst.

## Ablage-Profil: eigene Ordnerstruktur, Regeln und Dateinamen

Unter **Einstellungen → Ablage & Ordner → Ablage-Profil** passt du PaperOtter an deine eigene Ablage an. Die App kennt keine fest eingebauten Kategorien mehr, sondern legt nach deinem Profil ab.

**So richtest du es ein (einmalig):**

1. **Einlesen** antippen. Die App liest die Ordner in deinem Zielordner ein (Google Drive oder NAS, 2–4 Ebenen tief oder „Alle Ebenen“ für die komplette Struktur, höchstens 2000 Ordner). Für Google Drive muss dafür in den Einstellungen ein Zielordner gewählt sein (z. B. „Dokumente“); fehlt er, bietet die App direkt „Ordner wählen“ an. „Ergänzen“ fügt fehlende Ordner hinzu, „Ersetzen“ übernimmt genau die eingelesene Struktur. Gleich benannte Ordner behalten dabei ihre Zuordnung.
2. Im Reiter **Ordner** einen Ordner antippen und einstellen:
   - **Automatische Unterordner:** *Pro Jahr* (z. B. `Lohnabrechnungen/2026`), *Pro Person* (z. B. `Rente/Alex`) oder *Pro Person › Jahr* (z. B. `Steuererklärung/Alex/2025`). Fehlende Ordner legt die App beim Ablegen selbst an.
   - **Eigener Dateiname**, z. B. `{monat} {typ} {absender}` für `2026-03 Lohnabrechnung Musterfirma.pdf`.
   - **Nicht als Ziel wählbar** für Ordner, in die nichts gescannt wird (die Unterordner bleiben wählbar).
   - Mit **▲▼**, **+ Unterordner** und **Verschieben …** ordnest du den Baum um.
3. **Dateinamen:** Ohne Einstellung gilt das **Standardmuster** (siehe unten). Wer es anders möchte, tippt auf **Dateinamen** und wählt ein Schema für alle Ordner, z. B. `{datum} {typ} {absender} {betreff}` → `2025-03-14 Kaufvertrag Fahrrad.pdf`.
4. **Speichern.** Das Profil landet in der Archiv.json im Zielordner und gilt auf allen Handys.

Alternativ lädt **Mehr … → Vorlage „Privathaushalt“** eine nummerierte Struktur (00 Eingang bis 12 Sonstiges).

**Standardmuster für Dateinamen (seit 1.23):** Datum, worum es geht, von wem.

| Schreiben | Dateiname |
|---|---|
| normal | `2026-03-27 Einkommensteuerbescheid 2025 Finanzamt Musterstadt.pdf` |
| jeden Monat | `2026-11 Lohnabrechnung Musterfirma.pdf` (Monat statt Tag) |
| Rechnung, Quittung, Kassenbon | `2026-10-19 Zahnarztrechnung Zahnreinigung Praxis Linde Reuter.pdf` (mit dem, was bezahlt wurde) |
| Zeugnis, Fahrzeugpapiere | `2019-02-01 Zeugnis Berufsschule Klassenstufe 2.pdf` (ohne Absender) |

Rechtsformen wie „GmbH“ fallen im Dateinamen weg. Stehen auf einem Kassenbon mehrere Artikel, zeigt die App sie unter dem Betreff als Knöpfe; der angetippte kommt in den Namen.

**Jahresordner:** Liegen in einem Ordner schon Jahresordner (`Lohnabrechnungen/2025`, `…/2026`), legt die App dort weiter ab und legt neue Jahre selbst an. Es zählt das Jahr, um das es geht: Der Steuerbescheid für 2025 kommt nach `2025`, auch wenn er 2026 geschrieben wurde.

**Beim Prüfen** steht oben der Ordner mit dem Grund („Regel …“, „wie bisher bei …“ oder „erkannt am Inhalt“), darunter der ganze Dateiname. Den Ordner kannst du antippen und mit Suche aus dem Baum wählen.

**Regeln „Wenn …, dann …“** (Reiter **Regeln**):

- Bedingungen: *Absender ist*, *Text enthält*, *Dokumenttyp ist*, *Betreff enthält*. Alle müssen passen. Mehrere Wörter mit Komma bedeuten „eines davon“ (`Lohnabrechnung, Entgeltabrechnung`).
- Ziel: Ordner, optional Dokumenttyp und Person.
- Die **oberste passende Regel gewinnt**, sortieren mit ▲▼. **Regel testen** zeigt, auf welche gespeicherten Dokumente sie passen würde.
- Meist musst du Regeln gar nicht selbst schreiben: Gibt es für einen Absender noch keine Regel, fragt die App nach dem Speichern **„Immer so ablegen?“**. „Ja, immer“ legt die Regel an. Hat eine Regel gegriffen und du wählst einen anderen Ordner, bietet die App an, die Regel anzupassen. Die Frage lässt sich in den Einstellungen abschalten.

**Absender-Kurznamen** (Reiter **Absender**): „Musterfirma Technik GmbH“, „MUSTERFIRMA TECHNIK“ usw. werden zu **Musterfirma** – im Dateinamen und in Regeln. Neue Schreibweisen lernt die App automatisch, wenn du beim Prüfen den erkannten Absender änderst.

**Weitergeben:** **Mehr … → exportieren** speichert das komplette Profil (Ordner, Regeln, Absender, Typen, Namensschema) als Datei. Jemand anderes importiert sie mit **Mehr … → importieren** und hat sofort dieselbe Struktur; seine eigenen Profile (Personen) bleiben.

**Für Neugierige:** Seit Version 1.13 hat die Archiv.json `"version": 2`. Ordner verweisen mit `parent` auf den übergeordneten Ordner und haben optional `sub` (`year`, `profile`, `profileYear`) und `scheme`. Dazu kommen die Listen `rules` und `senders` sowie `nameScheme`. Alte Archiv.json-Dateien (Version 1) übernimmt die App automatisch.

## Profile hinzufügen und löschen

Unter **Einstellungen → Ablage & Ordner → Profile** steht jedes Profil mit einem **−** daneben. Darunter ist der Knopf **+ Profil hinzufügen**. Es gehen höchstens 10 Profile, mindestens eines bleibt immer.

- **Hinzufügen:** Name eingeben, fertig. Ist „Ordner je Profil“ an, legt die App den Ordner beim ersten Dokument dieses Profils an.
- **Löschen:** Das Profil verschwindet aus der Auswahl. Ordner und Dokumente in Drive bzw. auf dem NAS bleiben unverändert. Noch nicht übertragene Scans dieses Profils ordnet die App dem ersten verbleibenden Profil zu.
- **Umbenennen:** Namen ändern und auf **Profile speichern** tippen.

Die Änderung landet wie alle Archiv-Änderungen in der Archiv.json. Ein zweites Handy übernimmt sie beim nächsten Abgleich, auch das Löschen.

## Zu zweit ein Archiv nutzen

1. Öffne auf dem PC drive.google.com, klicke mit rechts auf deinen PaperOtter-Ordner und wähle **Teilen**. Trag die Gmail-Adresse deiner Partnerin als **Bearbeiterin** ein.
2. Trag ihre Adresse in der Cloud Console unter **Zielgruppe → Testnutzer** ein.
3. Sie installiert dieselbe APK, verbindet sich unter Einstellungen → Speicherort & Konten mit ihrem Google-Konto und tippt auf **Ordner wählen → Für mich freigegeben → PaperOtter → Diesen Ordner wählen**.
4. Die App übernimmt die vorhandene Archiv.json. Beide nutzen dann dieselben Profile und Kategorien, und Änderungen werden zusammengeführt. Die gelernten Zuordnungen (Regeln.json) teilt ihr ebenfalls.

## Schnellzugriff, Benachrichtigungen, Sperre

- **Direkt scannen:** Drück lange auf das App-Symbol und wähl **Scannen**. Oder füge im Schnellzugriff (zweimal vom oberen Rand wischen → Stift-Symbol) die Kachel **PaperOtter scannen** hinzu.
- **Benachrichtigungen:** Die App meldet sich, wenn eine neue Google-Anmeldung nötig ist oder ein Upload fehlschlägt.
- **App-Sperre:** Unter Einstellungen → Sicherheit. Beim Öffnen und nach mehr als 30 Sekunden im Hintergrund fragt die App nach Fingerabdruck oder PIN.
- **Aufräumen:** Unter Einstellungen → Übertragung löscht die App lokale PDFs nach 7, 30 oder 90 Tagen, sobald sie sicher in Drive liegen.
- **Protokoll teilen:** Unter Einstellungen → Hilfe & Diagnose verschickst du das Geräteprotokoll zum Beispiel per Mail. Abstürze stehen jetzt auch darin.

## Poststapel abarbeiten

- **Automatisch auslösen:** Für den Ständer. Tipp in der Kamera auf **Auto: Aus** und wähl, ob jedes Blatt eine Seite oder ein eigenes Dokument ist. Liegt das Blatt gut eine Sekunde ruhig, nimmt die App es auf und übernimmt den Zuschnitt nach 3 Sekunden. Tippst du vorher auf den Bildschirm, hält sie an. Sieht der Rahmen schief aus, wartet sie auf dich. Danach legst du einfach das nächste Blatt auf; dasselbe Blatt nimmt sie nicht zweimal auf. Rund um das Blatt sollte etwas dunkle Unterlage zu sehen sein.
- **Stapel-Scan:** Nach der ersten Seite erscheint über den Knöpfen **„＋ Nächstes Dokument“**. Damit schließt du ein Dokument ab und scannst gleich das nächste. Mit **Fertig** prüfst du alle Dokumente nacheinander.
- **Automatisch drehen:** Findet die Texterkennung kaum Text, probiert die App die Seite gedreht und übernimmt die beste Ausrichtung („Seite 2 automatisch gedreht“).
- **Leere Seiten:** Leere Rückseiten erkennt die App nach der Erkennung und bietet an, sie zu entfernen.
- **Seite neu aufnehmen:** Im Prüfen-Bildschirm auf eine Seite tippen → **Neu aufnehmen**. Nur diese Seite wird ersetzt und neu gelesen.

## Fristen, Stand und Erinnerungen

Beim Prüfen gibt es die Felder **Frist** und **Stand** (—, Offen, Bezahlt, Erledigt). Findet die Texterkennung eine Frist, trägt die App sie ein und setzt den Stand auf „Offen“. Sie erkennt dafür Formulierungen wie „zahlbar bis“, „fällig am“, „Einspruch bis“, „spätestens“ oder „innerhalb von 14 Tagen“. Steht im Brief, dass per Lastschrift abgebucht wird, bleibt die Frist nur zur Info, und es kommt keine Erinnerung.

- **Erinnerung:** Bei Stand „Offen“ mit Frist meldet sich die App vorher (Einstellungen → Fristen & Erinnerungen: 1 Tag, 3 Tage oder 1 Woche) und am Tag der Frist. In der Benachrichtigung gibt es „Erledigt“ und „Morgen erinnern“.
- **Startseite:** Offene Fristen stehen unter **Zu erledigen**, die nächste zuerst. Überfällige Fristen sind rot markiert.
- **Ändern:** Dokument antippen, dann „Als bezahlt markieren“, „Frist ändern…“ oder „Als offen markieren“. Das geht auch bei schon abgelegten Dokumenten, die App zieht die Metadaten in Drive bzw. auf dem NAS nach.
- **Archiv-Ansicht:** Der Filter „Nur offene (Fristen)“ zeigt alle offenen Dokumente, auch die vom Partner-Handy. Lange drücken markiert ein Dokument als erledigt oder wieder als offen.

**Steuerrelevant:** Den Schalter gibt es beim Prüfen, im Dokument-Menü und in der Archiv-Ansicht (Filter „Nur steuerrelevante“).

**Schon abgelegt?** Vor dem Speichern prüft die App, ob es ein Dokument mit gleicher Rechnungsnummer gibt oder mit gleichem Datum und Betrag bzw. gleichem Datum, Absender und Betreff. Dann fragt sie nach. Verglichen wird mit den Dokumenten auf dem Handy und mit dem zuletzt geladenen Stand der Archiv-Ansicht.

## Steuer-Paket

In der Archiv-Ansicht tippst du auf **Steuer-Paket erstellen …** und wählst das Jahr. Die App erstellt eine ZIP-Datei mit:

- allen PDFs dieses Jahres, die als steuerrelevant markiert sind, sortiert in Ordner je Kategorie. Dazu gehören die Dokumente vom Partner-Handy und Scans, die noch nicht übertragen sind.
- `Übersicht JAHR.csv`: Datum, Absender, Betreff, Kategorie, Typ, Profil, Betrag und Dateiname, mit der Summe der Beträge. Excel öffnet die Liste direkt.

Danach kannst du die ZIP-Datei speichern (Dateien, Drive) oder verschicken (E-Mail an den Steuerberater). Kann ein PDF nicht geladen werden, z. B. weil das NAS unterwegs nicht erreichbar ist, steht es unten in der Liste.

## Scan-Filter

Im Zuschnitt-Bildschirm gibt es über den Knöpfen den Knopf **Filter**. Die Auswahl gilt auch für die nächsten Scans:

- **Farbe:** unverändert.
- **Graustufen:** wie bisher.
- **Schwarzweiß (Dokument):** Papier wird weiß, Schrift schwarz, Schatten verschwinden. Ideal für Briefe. Die Seite kommt als 1-Bit-Bild ins PDF und ist dadurch etwa 10-mal kleiner.
- **Schatten entfernen (Farbe):** Papier wird gleichmäßig weiß, Farben (Logos, Stempel) bleiben.
- **Farbe kräftig:** mehr Sättigung und Kontrast für Fotos und farbige Unterlagen.

## PDFs zusammenfügen und trennen

Das geht bei Dokumenten, die noch auf dem Handy liegen und noch nicht abgelegt sind. Dokument antippen, dann:

- **Mit anderem Dokument zusammenfügen…:** Die Seiten des gewählten Dokuments kommen hinten an. Es bleiben die Angaben des ersten Dokuments.
- **Dokument trennen…:** Seite wählen, nach der getrennt wird. Der hintere Teil wird ein eigenes Dokument mit denselben Angaben, die App öffnet es gleich zum Prüfen.

Selbst gescannte PDFs bleiben dabei PDF/A. Der erkannte Text bleibt durchsuchbar.

## Abgelegte Dokumente nachträglich ändern (seit 1.17.1)

Falsch einsortiert oder falscher Name? **Angaben bearbeiten** gibt es jetzt auch nach dem Ablegen:

- Startseite: Dokument antippen → **Bearbeiten**.
- Archiv: Dokument lange drücken → **Angaben bearbeiten** (geht auch für Dokumente, die auf einem
  anderen Handy abgelegt wurden).

Ändere Ordner, Typ, Datum, Absender, Betreff usw. und tippe **Speichern**. PaperOtter verschiebt die
Datei dann in Google Drive (und ggf. auf dem NAS) in den neuen Ordner, benennt sie passend um und
schreibt Beschreibung und Metadaten neu. Das dauert ein paar Sekunden; die Archiv-Liste zeigt die
neuen Angaben nach dem nächsten Aktualisieren. Leer gewordene alte Ordner bleiben in Drive stehen.

## In Drive gelöscht oder im Papierkorb (seit 1.19)

Löschst du eine abgelegte PDF direkt in Google Drive, merkt PaperOtter das jetzt:

- **Startseite:** Die App prüft höchstens alle 10 Minuten, ob die abgelegten Dateien noch in Drive
  liegen. Fehlt eine, steht beim Dokument **„⚠ Im Drive-Papierkorb“** oder **„⚠ In Google Drive
  gelöscht“**, und die Karte oben zeigt, wie viele es sind.
- **Archiv:** Beim Aktualisieren werden solche Einträge rot markiert. Mit dem Filter **„Nicht mehr
  in Drive“** siehst du nur diese.

Was du dann tun kannst (Dokument antippen bzw. im Archiv lange drücken):

- **Aus dem Drive-Papierkorb zurückholen** – solange die Datei noch im Papierkorb liegt (30 Tage).
- **Erneut in Google Drive ablegen** – wenn sie endgültig gelöscht ist, aber noch auf dem Handy liegt.
- **Eintrag entfernen** – das Dokument verschwindet aus PaperOtter und aus dem Archiv. Das ist richtig,
  wenn du die Datei absichtlich gelöscht hast, z. B. weil sie doppelt war.

**Doppelte Dateien:** Liegt genau dieselbe PDF schon im Zielordner, legt PaperOtter keine zweite Kopie
mehr an. Das Dokument zeigt dann „⚠ Gleiche Datei liegt schon in Drive“. Du kannst die vorhandene
Datei ansehen, das Dokument löschen oder **Trotzdem ablegen** wählen.

## Datum beim Prüfen (seit 1.17)

- **Heute** neben dem Datumsfeld setzt das heutige Datum.
- Stehen im Text mehrere Daten, zeigt die App sie darunter als Knöpfe („Im Text: 10.12.2026 ·
  03.11.2026 …“). Antippen übernimmt das Datum.
- Erkennung: Zuerst zählt ein Datum hinter „Datum:“, „Rechnungsdatum“ oder „Ort, den …“. Wörter wie
  „Geburtsdatum“, „geb.“ oder „*“ vor einem Datum heißen: kein Dokumentdatum. Ohne solche Hinweise
  nimmt die App das erste Datum der letzten 13 Monate, sonst das erste überhaupt.
- **Lernen:** Ersetzt du ein erkanntes Datum durch ein über ein Jahr späteres, merkt sich die App das
  falsche Datum (z. B. dein Geburtsdatum) und nimmt es nie wieder. Zurücksetzen: Einstellungen → Gelerntes →
  „Gelernte Daten vergessen“.

## Automatisch ausgefüllte Felder (seit 1.22)

Die App bewertet das ganze Dokument, statt beim ersten Stichwort stehen zu bleiben:

- **Dokumenttyp:** Die Überschrift zählt am meisten. Ein „Versicherungsschein“ wird Vertrag, auch wenn
  darin eine Rechnungsnummer steht. Ist der Typ eindeutig, geht er vor dem, was die App bei diesem
  Absender gelernt hat. Regeln, die nur auf den Absender schauen, ändern dann nur noch den Ordner.
  Gibt es im Ablage-Profil einen Typ „Angebot“ oder „Lohnabrechnung“, wird er benutzt, sonst
  „Allgemeines Dokument“.
- **Absender:** Firmenname mit Rechtsform, Behörde, Praxis usw. Beim Speichern merkt sich die App
  USt-IdNr. und Internet-Adresse des Absenders (in der Archiv.json) und erkennt ihn daran wieder, auch
  wenn der Firmenname schlecht lesbar ist oder anders lautet.
- **Betreff:** Betreffzeile, sonst die Überschrift, sonst der Name der importierten PDF-Datei.
- **Ordner:** Ohne Regel und ohne gelernte Zuordnung schlägt die App einen Ordner vor, der heißt wie der
  Absender, sonst den passenden Bereich (z. B. „Versicherungen“) und darin den passenden Unterordner.
- **Betrag:** nur noch Endbeträge, bei Versicherungen der Beitrag. **Referenz:** Vertrags-,
  Versicherungsschein-, Antrags- oder Angebotsnummer.
- **Frist:** Widerrufsfristen und Fristen aus Vertragsbedingungen zählen nicht mehr.

## Standardregelwerk (seit 1.22)

Die App bringt Regeln für über 100 Dokumentarten mit, von der Stromabrechnung bis zum
Steuerbescheid, und kennt über 200 große Absender. Die vollständige Liste steht in
[REGELWERK.md](REGELWERK.md). Eine Dokumentart bestimmt Typ, Ordner und bei wiederkehrenden Schreiben
den Betreff („Stromabrechnung 2026“, „Lohnabrechnung November 2026“).

**Anpassen durch Scannen:** Ändere beim Prüfen einfach Ordner, Typ oder Betreff. Die App merkt sich das
für genau diesen Absender und diese Dokumentart. Aus „Strom 2025“ macht sie beim nächsten Mal „Strom
2026“. Schreiben derselben Art von neuen Absendern kommen in denselben Ordner.

**Anpassen von Hand:** Einstellungen → Ablage & Ordner → **Standardregelwerk**. Dort steht zu jeder Art
der Zielordner. Antippen: Ordner oder Typ wählen, zurücksetzen oder die Art ausschalten.

**Reihenfolge:** 1. eigene Regel mit genauen Bedingungen, 2. gelernt für Absender und Dokumentart,
3. von Hand gewählter Ordner im Standardregelwerk, 4. eigene Regel nur auf den Absender, 5. gelernt für
den Absender, 6. Ordner, der heißt wie der Absender, 7. gelernt für die Dokumentart,
8. Standardregelwerk. Die Punkte 4 und 5 gelten nicht, wenn der Ordner erkennbar für etwas anderes da ist
(eine Rechtsschutzversicherung kommt nicht nach „Haftpflicht & Hausrat“). In eigenen Regeln gibt es die
neue Bedingung **Dokumentart ist**.

## Felder beim Prüfen: was gehört wohin?

Oben steht nur, was jedes Dokument braucht: Ordner, Dateiname, Datum, Absender und Betreff. Alles andere
(Dokumenttyp, Betrag oder Referenz, Frist, Stand, Steuer, Anmerkung) liegt hinter **Mehr Angaben**.
**Speichern** bleibt unten immer sichtbar.

- **Orange mit ⚠:** Hier hat die App geraten oder nichts gefunden. Unten steht die Liste dieser Felder,
  antippen springt zum ersten. Sobald du ein Feld änderst, ist die Markierung weg. Speichern geht auch mit
  Markierung. Bei einem neuen Absender erscheint sie nur beim ersten Mal.
- **Zeilen antippen:** Tippst du in Absender, Betreff, Betrag oder Referenz, zeigt die App darunter passende
  Zeilen aus dem Text. Antippen übernimmt sie.

| Feld | Was hinein gehört | Wo es auftaucht |
|---|---|---|
| **Absender** | Wer das Dokument geschickt hat, z. B. „Stadtwerke“, „HUK-Coburg“ | Dateiname, Archiv-Suche, Regeln |
| **Betreff** | Worum es geht, kurz in 1–3 Wörtern: „Strom 2026“, „Kfz-Versicherung Auto“, „Nebenkosten Wohnung“ | Dateiname (`{betreff}`), Archiv-Suche |
| **Referenz** | Eine Nummer, unter der dich der Absender führt: Vertrags-, Kunden-, Versicherungsnummer oder Aktenzeichen | Archiv-Suche, PDF-Eigenschaften – nicht im Dateinamen |
| **Betrag** (statt Referenz bei Rechnung und Kassenbon) | Endbetrag | Archiv-Summe, Suche |
| **Anmerkung** (unter „Mehr Angaben“) | Freier Text nur für dich, z. B. „Widerspruch eingelegt am 3.1.“ | Archiv-Suche |

**Schon bezahlt?** Liegt die Fälligkeit einer gescannten Rechnung schon in der Vergangenheit, fragt die App nach, statt dich an eine bezahlte Rechnung zu erinnern.

Bei Lernunterlagen heißt „Betreff“ stattdessen „Titel oder Thema“.

## Archiv durchsuchen

Oben rechts **Archiv** zeigt alle Dokumente des Archivs – auch die vom Partner-Handy und die der
NAS-Version, sofern deren Metadaten in `.papernest/Metadaten` liegen.

- Suchfeld: sucht in Absender, Betreff, Datum, Betrag, Referenz, Zusatzfeldern und im erkannten
  Text der Dokumente (ä/ae und ß/ss werden gleich behandelt). Der Text steht seit 1.11 mit in den
  Metadaten, deshalb klappt die Suche auch mit dem NAS und ohne Internet, aber nur für Dokumente
  ab 1.11.
- Filter nach Profil, Kategorie, Dokumenttyp und Jahr. Oben steht die Anzahl und die Summe der
  Beträge der gefilterten Dokumente (z. B. alle Rechnungen 2026 der Kategorie „Auto“).
- **Im PDF-Text suchen** nutzt die Volltextsuche von Google Drive – findet also auch Wörter, die nur
  im eingescannten Text stehen.
- Antippen öffnet das PDF im eigenen PDF-Viewer (siehe unten), lange drücken zeigt „In Google Drive
  öffnen“, Ordner, Link teilen und alle Angaben.

Beim ersten Öffnen werden alle Metadaten geladen, danach nur noch neue und geänderte.

## PDF-Viewer

Seit 1.14 zeigt PaperOtter PDFs selbst an, ohne andere App und ohne Google-Bibliothek. Gezeichnet
wird mit dem in Android eingebauten PdfRenderer, die Suche nutzt PDFBox (ist schon für die
PDF-Erstellung in der App).

- Öffnen: im Archiv ein Dokument antippen (wird dafür kurz aus Drive bzw. vom NAS geladen) oder auf
  der Startseite ein Dokument antippen → „Öffnen“.
- Alle Seiten untereinander, wischen zum Blättern. Unten steht „Seite 2 / 5“.
- Mit zwei Fingern zoomen (bis 8-fach), doppelt tippen wechselt zwischen 2,5-fach und ganzer Breite.
  Nach dem Zoomen wird der sichtbare Ausschnitt nach einem kurzen Moment gestochen scharf.
- **Suchen** (oben rechts): sucht im Text des PDFs, bei Scans also im erkannten Text. Treffer werden
  gelb markiert, der aktuelle orange; mit ▲ ▼ springst du zwischen den Treffern. PDFs, die nur aus
  Bildern bestehen, haben keinen Text – dann steht „kein Text“.
- Menü (⋮): **Teilen**, **In anderer App öffnen**, **In Google Drive öffnen**.
- Mit Passwort geschützte PDFs kann der Viewer nicht anzeigen; dann gibt es den Knopf „In anderer App
  öffnen“.

### PDFs vom Handy ansehen und aufnehmen (seit 1.15)

PaperOtter steht als App zum Öffnen von PDFs bereit. Tippst du z. B. in Gmail auf einen PDF-Anhang
oder in „Eigene Dateien“ auf einen Download, kannst du **PaperOtter** auswählen (beim ersten Mal ggf.
„Nur einmal“ oder „Immer“). Das PDF öffnet im Viewer, unten gibt es den Knopf **„In PaperOtter
aufnehmen“**: Er schickt das PDF in die Prüfung wie beim Import, danach wird es abgelegt. Schaust du
es nur an, passiert nichts weiter.

Auch beim Prüfen eines importierten PDFs gibt es jetzt den Knopf **„PDF ansehen“**.

## Eingang und nicht erfasste PDFs in Google Drive (seit 1.15)

Das Archiv kennt nur Dokumente, die über PaperOtter abgelegt wurden. PDFs, die du selbst in Drive
hochlädst, holst du so herein:

- **Eingang (Briefkasten):** Lege im Zielordner einen Ordner **„00 Eingang“** an (oder „Eingang“,
  „Posteingang“, „Inbox“ – Nummern vorne sind egal). Was du dort hineinlegst (vom PC, aus Mails …),
  zeigt die Startseite als Karte „📥 Eingang: 2 neue PDFs“ an (geprüft beim Öffnen der App,
  höchstens alle 3 Minuten). „Ansehen und einsortieren“ öffnet die Liste.
- **Nicht erfasst:** Im Archiv unter **„Nicht erfasst“** stehen alle anderen PDFs im Zielordner (und
  seinen Unterordnern) ohne PaperOtter-Kennung, z. B. alte Dokumente. Mit dem Filterfeld suchst du
  nach Name oder Ordner. Der Ordner `.papernest` wird ausgelassen.
- In beiden Listen: **Antippen** lädt das PDF und zeigt es im Viewer mit **„In PaperOtter
  aufnehmen“**. **Lange drücken** bietet „Ansehen“, „Aufnehmen“ und „In Google Drive öffnen“. Der
  Knopf oben nimmt alle angezeigten auf einmal auf (höchstens 20 pro Durchgang, sie werden dann
  nacheinander geprüft).
- **Ablageort bei „Nicht erfasst“ (seit 1.18):** Beim Prüfen steht oben „📍 Liegt in Google Drive
  unter: …“ und der Schalter **„Am bisherigen Ort lassen“** ist an: Das Dokument bleibt in seinem
  Ordner (wird nur nach deinem Schema umbenannt und bekommt alle Angaben). Würden deine Regeln oder
  die gelernte Zuordnung es woanders ablegen, steht darunter ein Hinweis wie „Nach deinen Regeln käme
  es nach 07 Arbeit › Verträge (Regel „Musterfirma“)“ mit dem Knopf **„Stattdessen dorthin verschieben“**.
  Wählst du von Hand einen anderen Ordner, wird der Schalter ausgeschaltet. In diesem Modus fragt die
  App nicht „Immer so ablegen?“. Beim **Eingang** wird dagegen normal nach dem Ablage-Profil
  einsortiert.
- **Nach dem Ablegen** verschiebt PaperOtter das Original in den **Papierkorb von Drive** (dort 30
  Tage wiederherstellbar). So gibt es keine Duplikate. Verwirfst du ein Dokument beim Prüfen, bleibt
  das Original unverändert liegen. Solange ein Dokument noch übertragen wird, steht es in der Liste
  als „wird gerade aufgenommen“.
- Das geht nur mit Google Drive, nicht im reinen NAS-Betrieb. Bilder (JPG) im Eingang werden nicht
  angezeigt; die bitte über „Importieren“ holen.

## Langzeitarchiv-PDF (PDF/A)

Gescannte Dokumente werden als **PDF/A-2b** gespeichert, dem Standard für Langzeitarchivierung
(eingebettetes Farbprofil, keine externen Abhängigkeiten). Zusätzlich stehen die Angaben
(Absender, Betreff, Datum, Profil, Kategorie, Typ, Betrag, Referenz, Zusatzfelder, Dokument-UUID)
als XMP-Metadaten in der PDF – sie bleiben also auch erhalten, wenn die Datei woanders landet.
Jeder Bau prüft Beispiel-PDFs mit veraPDF, dem Referenz-Prüfprogramm (Status „PDF/A“ am Commit).
Importierte PDFs bleiben unverändert.

## NAS statt oder zusätzlich zu Google Drive

Unter **Einstellungen → Speicherort & Konten** wählst du:

- **Google Drive**: wie bisher.
- **NAS (SMB)**: Ablage auf deinem NAS wie bei PaperNest 0.2.1.
- **Google Drive und NAS**: Jedes Dokument landet an beiden Orten. Bist du unterwegs, geht es sofort nach Drive. Die NAS-Kopie wartet, bis das NAS wieder erreichbar ist (Heim-WLAN), und wird dann automatisch nachgeholt.

So richtest du das NAS ein (Einstellungen → Speicherort & Konten → Abschnitt „NAS (SMB)“):

1. **Adresse:** IP-Adresse oder Name des NAS, z. B. `192.168.0.10` oder `nas.fritz.box`.
2. **Freigabe und Ordner:** Name der Freigabe, optional mit Unterordner, z. B. `Dokumente` oder `home/Scans`.
3. **Benutzer und Passwort** des NAS-Kontos. Bei einer Domäne schreibst du `DOMÄNE\benutzer`. Das Passwort liegt verschlüsselt auf dem Handy (Android-Keystore).
4. **Speichern und Verbindung testen**. Dabei prüft die App auch, ob sie schreiben darf.

Das NAS muss SMB 2 können. Das gilt für alle üblichen Geräte (Synology, QNAP, Fritzbox-NAS, Windows-Freigaben).

Ablage und Einstellungen sind dieselben wie in Drive: `[Profil /] Kategorie [/ Kurs] [/ Jahr] / Datei`, dazu `.papernest/Konfiguration/Archiv.json` und `.papernest/Metadaten`. Liegt auf dem NAS schon ein Archiv von PaperNest 0.2.1, übernimmt die App es, wenn nur das NAS genutzt wird.

**Wenn Drive und NAS gemeinsam genutzt werden, gilt eine Archiv-Konfiguration für beide.** Liegt auf dem NAS ein anderes Archiv (z. B. das alte von PaperNest 0.2.1), meldet die App das. Mit **Einstellungen → Ablage & Ordner → Archiv im Speicherort ersetzen … → Auf dem NAS ersetzen** übernimmt das NAS dann die Kategorien der App. Die alte Archiv.json bleibt als `Archiv.json.alt-Datum` liegen, Ordner und Dokumente bleiben unverändert.

Auf dem NAS gibt es keine unsichtbaren Markierungen wie in Drive, die App findet Ordner deshalb über den Namen. Benennst du eine Kategorie in der App um, benennt die App den Ordner auf dem NAS beim nächsten Ablegen mit um. Benennst du dagegen nur auf dem NAS um, legt die App den alten Namen neu an.

Die **Archiv-Ansicht** liest bei „nur NAS“ die Metadaten vom NAS. PDFs werden zum Anzeigen oder Teilen kurz aufs Handy geladen. Die Volltextsuche gibt es nur mit Google Drive.

## Texterkennung: schnell oder genau

Unter **Einstellungen → Scan & Texterkennung** gibt es zwei Stufen:

- **Schnell** (Standard): die kleinen Tesseract-Sprachdaten `tessdata_fast`.
- **Genau**: die großen Sprachdaten `tessdata_best`. Sie erkennen schlechte Scans, kleine Schrift und Umlaute meist besser, dadurch werden Absender, Datum und Betrag zuverlässiger gefunden. Pro Seite dauert es etwa doppelt so lange.

Die automatische Drehung schiefer Seiten nutzt immer die schnelle Stufe. Die genauen Sprachdaten machen die APK etwa 20 MB größer. Sie stehen nicht im Git-Repo, sondern werden beim Bauen geladen (Stand 4.1.0, mit Prüfsumme). Baust du ohne Internet, fehlt „Genau“, und die App nutzt „Schnell“.

## Häufige Probleme

| Meldung | Ursache und Lösung |
|---|---|
| „Anmeldung fehlgeschlagen … Code 10“ | Android-Client fehlt, oder Paketname bzw. SHA-1 stimmt nicht. Schritt 3 prüfen. Nach Änderungen 5 Minuten warten. |
| „Drive antwortet nicht … Google Drive API aktiviert?“ | Schritt 3.3: Die Drive API ist nicht eingeschaltet. |
| „Access blocked: app has not completed verification“ | Dein Konto fehlt bei den Testnutzern (Schritt 3.5). |
| „Google-Anmeldung erneut nötig“ | Siehe oben unter „Testmodus“. In den Einstellungen neu verbinden. |
| Bibliotheken werden nicht gefunden (Gradle-Fehler) | Internetverbindung prüfen und dann **File → Sync Project with Gradle Files** ausführen. |
| Upload hängt | Unter Einstellungen → Hilfe & Diagnose → **Geräteprotokoll** steht die Ursache. |

## Was anders ist als bei PaperNest 0.2.1

- **Ziel:** Google Drive, NAS oder beides. Beim NAS fallen die WLAN-Kopplung, die VPN-Abfrage und die Standort-Erlaubnis weg. Ist das NAS nicht erreichbar, versucht es die App später automatisch erneut.
- **Texterkennung:** wie bisher Tesseract mit den Sprachen Deutsch und Englisch.
- **Metadaten:** wie bisher als JSON in `.papernest/Metadaten`. Zusätzlich stehen die Angaben an der Datei in Drive (Beschreibung und App-Eigenschaften).
- **Archiv:** Bestehende Dokumente auf dem NAS werden nicht automatisch nach Drive kopiert.

## Projektaufbau (für Neugierige)

| Datei | Aufgabe |
|---|---|
| `MainActivity` | Startseite, Dokumentliste, Import, „Teilen“-Empfang |
| `ScanActivity`, `CropView`, `QuadOverlayView` | Kamera, Live-Rahmen, Zuschnitt mit Lupe |
| `scan/…`, `cpp/` | Eckenerkennung aus MakeACopy (DocQuadNet-256 mit NCNN, Nachbearbeitung, Edge-Snapping) |
| `ReviewActivity` | Seiten prüfen, Angaben bearbeiten, speichern |
| `Rulebook`, `RulebookData`, `Filing` | Standardregelwerk: Dokumentarten, bekannte Absender, Entscheidung über Ordner und Typ |
| `Classifier`, `FolderGuess` | Erkennungsregeln für Datum, Absender, Typ usw. und Ordner-Vorschlag (mit Unit-Tests) |
| `Ocr`, `PdfBuilder` | Texterkennung und durchsuchbares PDF |
| `DriveAuth`, `DriveApi`, `DriveArchive` | Google-Anmeldung, Drive-Zugriff, Ablage in Drive |
| `Nas`, `NasArchive` | SMB-Zugriff (jcifs-ng) und Ablage auf dem NAS |
| `ConfigSync` | Abgleich von Archiv.json und Regeln.json mit Drive und NAS |
| `UploadWorker` | Warteschlange: legt Dokumente in Drive und/oder auf dem NAS ab |
| `SettingsActivity`, `FolderPickerActivity` | Einstellungen und Zielordner-Auswahl |
| `PdfViewerActivity`, `PdfPagesView`, `PdfSearch` | Eigener PDF-Viewer (Android-PdfRenderer) mit Zoom und Textsuche (PDFBox), „Öffnen mit PaperOtter“ |
| `DriveInbox`, `DriveFilesActivity` | Eingang und nicht erfasste PDFs in Drive finden, ansehen und aufnehmen |

## Lizenzen

- MakeACopy, © 2026 Christian Kierdorf, Apache License 2.0, https://github.com/egdels/makeacopy. Übernommen sind das Modell DocQuadNet-256 (auf 16-Bit-Gewichte verkleinert), die NCNN-Anbindung (`app/src/main/cpp`, `scripts/build_ncnn_android.sh`) und die Klassen unter `app/src/main/java/de/papernest/drive/scan/`. Die Änderungen sind jeweils im Dateikopf vermerkt.
- NCNN, © Tencent, BSD-3-Clause-Lizenz.
- Logo-Schriftzug aus der Schrift Sora (Light und Bold), © 2019 The Sora Project Authors, SIL Open Font License 1.1, https://github.com/sora-xor/sora-font. In der App liegt nur der Schriftzug „PaperOtter“ als Vektorgrafik (`res/drawable/logo_header.xml`), nicht die Schrift selbst.
- Symbole der unteren Leiste (Haus, Ordner, Zahnrad) aus Material Icons von Google, Apache License 2.0, https://github.com/google/material-design-icons (`res/drawable/ic_nav_*.xml`).
- Tesseract OCR und Tesseract4Android, Apache License 2.0. Die Sprachdaten (`tessdata_fast` und `tessdata_best`, Deutsch und Englisch) stehen ebenfalls unter Apache License 2.0.
- PdfBox-Android, Apache License 2.0.
- jcifs-ng (NAS-Zugriff), GNU LGPL 2.1, https://github.com/AgNO3/jcifs-ng. Dazu kommen BouncyCastle (MIT-Lizenz) und SLF4J (MIT-Lizenz).

Die vollständigen Lizenztexte findest du in der App unter **Einstellungen → Hilfe & Diagnose → Open-Source-Lizenzen** und im Ordner `app/src/main/assets/licenses/`.
