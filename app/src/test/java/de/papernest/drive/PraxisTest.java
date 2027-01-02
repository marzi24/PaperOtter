package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import org.junit.Test;

/**
 * Zwoelf Schreiben aus der Praxis mit den Lesefehlern, die Tesseract dabei gemacht hat. Namen,
 * Nummern und Orte sind erfunden. Geprueft wird vor allem, was am Ende zaehlt: Dateiname und Ordner.
 */
public class PraxisTest {

  private static final LocalDate TODAY = LocalDate.of(2027, 1, 2);

  private static ArchiveConfig config() {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "");
    c.categories.clear();
    String[] tree = {
      "00 Eingang", "01 Persönliches", ">Urkunden & Ausweise", "03 Auto", ">Skoda Octavia RS", ">>Kauf & Zulassung",
      ">>Kredit", ">Opel Corsa", "04 Finanzen", ">Banken & Depot", ">>comdirect", ">>Sparkasse", ">Rente", ">>Alex",
      ">>Kim", "05 Versicherungen", ">Haftpflicht & Hausrat", ">Kfz", "06 Gesundheit", "07 Arbeit", ">Lohnabrechnungen",
      ">>2024", ">>2025", ">>2026", ">Verträge & Zeugnisse", "08 Hochschule & Ausbildung", ">00 Ausbildung",
      ">12 Zeugnisse und Bestätigungen", "09 Steuern & Behörden", ">Behörden", ">Steuererklärung", ">>Alex", ">>>2020",
      ">>>2024", ">>Kim", "10 Einkäufe & Garantien", "11 Freizeit", ">Angeln", ">Urlaub", "12 Sonstiges"
    };
    ArchiveConfig.Item[] last = new ArchiveConfig.Item[5];
    for (String t : tree) {
      int depth = 0;
      while (t.charAt(depth) == '>') depth++;
      ArchiveConfig.Item it = new ArchiveConfig.Item(ArchiveConfig.newId(), t.substring(depth), null);
      if (depth > 0) it.parent = last[depth - 1].id;
      last[depth] = it;
      c.categories.add(it);
    }
    return c;
  }

  /** Dateiname und Ordner, wie sie der Pruefen-Bildschirm vorschlaegt: "Ordner | Name". */
  private static String filed(ArchiveConfig c, String text, boolean slip) {
    Classifier.Result r = Classifier.analyze(text, TODAY, c.profileNames(), null, c, null, slip);
    String sender = SenderNames.shortName(c, r.sender);
    if (sender.equals(r.sender)) sender = Rulebook.shortName(r.sender);
    Filing.Decision d =
        Filing.decide(c, new SenderRules(), c.categories, r, r.sender, sender, r.subject, text, r.docType);
    StringBuilder path = new StringBuilder();
    if (d.folder != null) for (ArchiveConfig.Item i : c.chain(d.folder)) path.append(path.length() > 0 ? "/" : "").append(i.name);
    String year = ArchiveConfig.yearFolder(c, d.folder, r.subject, r.date);
    if (!year.isEmpty()) path.append("/").append(year);
    LocalDate date = r.date == null ? TODAY : r.date;
    return path + " | " + NameScheme.render(c.effectiveScheme(d.folder), date, r.docType, sender, r.subject);
  }

  private static Classifier.Result read(String text) {
    return Classifier.analyze(text, TODAY, new String[] {"Alex"}, null, config());
  }

  static final String LOHN =
      "57B/59S 57811/600/2220 Abrechnung der Brutto/Netto-Bezüge\nfür November 2026 24.11.2026 1\n"
          + "TECHNIKER KRANKENKASSE 1729101 1111 2 30\n001 Gehalt L L J 4.000,00\nForm.-Nr. LOGN17\n"
          + "Personal-Nr. Geburtsdatum StKl Faktor Ki.Frbtr. Konfession\nSV-Nummer Krankenkasse KK % 8\n"
          + "Eintritt Austritt\nAnw. Std. Urlaub Std.\nSteuer-ID MFB\nZeitlohn Std. Überstd.\nBez. Std.\nBlatt:\nVJ Url.\n"
          + "Um. SV-Tg.\nPGRS BGRS\nDBA Midijob\nSt.-Tg.\nHinweise\nLohnart\nEinheit\nMenge\nFaktor\n"
          + "Bank SV-AG-Anteil GesamtkostenZus. AG-Kosten Konto\n"
          + "Musterfirma Automation GmbH*Musterstraße 5*12345 Musterstadt\n*Pers.-Nr. *Abt.-Nr. 02220*\n"
          + "Alex Musterweg 16 12345 Musterstadt Muster\nGesamt-Brutto\nSteuerrechtliche Abzüge\nNetto-Verdienst\n"
          + "Auszahlungsbetrag\nKirchensteuer\nSteuer-Brutto\n";

  @Test
  public void lohnabrechnung() {
    ArchiveConfig c = config();
    assertEquals("07 Arbeit/Lohnabrechnungen/2026 | 2026-11 Lohnabrechnung Musterfirma Automation.pdf", filed(c, LOHN, false));
    // einmal korrigiert, dann gilt der Kurzname
    SenderNames.learn(c, "Musterfirma", "Musterfirma Automation GmbH");
    assertEquals("07 Arbeit/Lohnabrechnungen/2026 | 2026-11 Lohnabrechnung Musterfirma.pdf", filed(c, LOHN, false));
    // neues Jahr: Ordner gibt es noch nicht, der Jahresordner kommt trotzdem
    assertTrue(filed(c, LOHN.replace("November 2026", "Januar 2027").replace("24.11.2026", "01.01.2027"), false)
        .startsWith("07 Arbeit/Lohnabrechnungen/2027 | 2027-01 Lohnabrechnung"));
  }

  @Test
  public void gelernterJahresordnerGiltNichtEwig() {
    ArchiveConfig c = config();
    ArchiveConfig.Item year = ArchiveConfig.byName(c.categories, "2026");
    SenderRules rules = new SenderRules();
    rules.learnKind("Musterfirma Automation GmbH", Rulebook.byName("Lohnabrechnung"), "", year.id, year.name, "", "", "2026-12-01T10:00:00Z");
    Classifier.Result r = read(LOHN);
    Filing.Decision d = Filing.decide(c, rules, c.categories, r, r.sender, r.sender, r.subject, LOHN, r.docType);
    assertEquals("Lohnabrechnungen", d.folder.name);
    assertEquals("2026", ArchiveConfig.yearFolder(c, d.folder, r.subject, r.date));
  }

  @Test
  public void erbschein() {
    assertEquals(
        "01 Persönliches/Urkunden & Ausweise | 2026-11-19 Erbschein Amtsgericht.pdf",
        filed(
            config(),
            "Ausfertigung\nAktenzeichen:\n31 VI 1234/26\nAmtsgericht Musterstadt\nMusterstadt, 19.11.2026\nErbschein\n"
                + "Otto Muster, geboren am 12.03.1950,\nverstorben am 09.09.2026,\nist beerbt worden von\n1. Alex Muster,\nzu 1/3\n",
            false));
  }

  @Test
  public void zeugnis() {
    // "Schule" am Zeilenende abgeschnitten, Ueberschrift ueber zwei Zeilen
    String t =
        "Anna-von-Beispiel-Sch\n12345 Musterstadt\nZeugnis der\nGewerblichen Berufsschule\n"
            + "Klassenstufe 2 Schuljahr 2018/2019 1. Schulhalbjahr\nVor- und Zuname Alex Muster\ngeboren am 01.02.1995\n"
            + "in Musterstadt\nAusbildungsberuf Industriemechaniker\nLeistungen in den einzelnen Fächern:\nPflichtfächer\n"
            + "Religionslehre — Berufsfachliche Kompetenz sehr gut\nDeutsch * Projektkompetenz sehr gut\nWahlpflichtfacher\n"
            + "Datum: 01.02.2019 : (Dienstsiegel + | Zac Otto Lehrer (OStR)\nder Schule) | Klasgenlehrer\nNotenstufen:\n";
    String want = "08 Hochschule & Ausbildung/12 Zeugnisse und Bestätigungen | 2019-02-01 Zeugnis Berufsschule Klassenstufe 2.pdf";
    assertEquals(want, filed(config(), t, false));
    assertEquals(want, filed(config(), t.replace("-Sch\n", "-Schule\n"), false));
  }

  @Test
  public void kontoantragOhneDatum() {
    String t =
        "Eröffnungsantrag Girokonto\nEinzelkonto\nX] Bitte eröffnen Sie für mich ein Girokonto Plus\n"
            + "(Bitte stellen Sie mir für das Girokonto eine Visa-Debitkarte zur Verfügung.)\n"
            + "Die mit * gekennzeichneten Felder sind Pflichtfelder | (Bei fehlender Angabe geht comdi\n"
            + "a a Nein * privater Nutzung aus. Die Eröffnut\ni\nNutzen Sie das Konto privat?\nPersönliche Angaben des Kunden\n"
            + "Sie sind bereits comdirect Kunde?\nDonn tragen Sie bitte hier Ihre 10-stellige Kundennummer ein. Diese finden Sie 2\n"
            + "Anrede* O Frau Herr Titel\nVorname* Alex\nName* Muster\nGeburtsdatum-/ort*\nStand 10/23\n";
    String want = "04 Finanzen/Banken & Depot/comdirect | 2023-10-01 Eröffnungsantrag Girokonto comdirect.pdf";
    assertEquals(want, filed(config(), t, false));
    // sauber gelesen steht die Mutterfirma im Kleingedruckten
    assertEquals(want, filed(config(), t + "comdirect - eine Marke der Commerzbank AG\n25449 Quickborn\nwww.comdirect.de\n", false));
  }

  static final String STEUER_1 =
      "12345 Musterstadt 27.03.2026\nAmtsplatz 1\nTel.: 01234/940-1006\nFinanzamt Musterstadt\nIdNr. 00 000 000 000\n"
          + "Steuernummer 00000/00000\n(Bitte bei Rückfragen angeben)\nFA, Amtsplatz 1, 12345 Musterstadt\n"
          + "DV0326 0,95 Deutsche Post Q\nHerrn Bescheid fiir 2025\nAlex Muster\nMusterweg 16 über\n12345 Musterstadt\n"
          + "Einkommensteuer,\nSolidaritätszuschlag und\nKirchensteuer\nFestsetzun 9\nArt der Steuerfestsetzung\n"
          + "Der Bescheid ist nach § 165 Abs. 1 Satz 2 AO teilweise vorläufig.\nFestgesetzt werden. .\nab Steuerabzug vom Lohn\n"
          + "ES Abrechnung (Stichtag 19.03.2026)\nDas Guthaben von 854,69 € wird t\n";
  static final String STEUER_2 =
      "Finanzamt Musterstadt\n| IdNr. 00 000 000 000, Steuernummer 00000/00000 Soil 3\nelte\n"
          + "Bescheid fiir 2025 über Ei n komme ns t e u e r, Solidaritétszuschlag und\nKirchensteuer vom 27.03.2026\n"
          + "Summe der Einkünfte (Übertrag) . lism |\nBerechnung der Steuer\n";

  @Test
  public void steuerbescheid() {
    String want =
        "09 Steuern & Behörden/Steuererklärung/Alex/2025 | 2026-03-27 Einkommensteuerbescheid 2025 Finanzamt Musterstadt.pdf";
    assertEquals(want, filed(config(), STEUER_1 + STEUER_2, false));
    assertEquals(want, filed(config(), STEUER_1, false));
  }

  @Test
  public void meldebescheinigung() {
    String t =
        "Herrn Personal-Nr, 00003065\nAlex Muster Versicherungs-Nr. 120101905001\nMusterstrafe 16\n12345 Musterstadt\n"
            + "Meldebescheinigung zur Sozialversicherung\nBescheinigung nach §25 DEUV\n"
            + "® Die folgenden Angaben wurden den Sozialversicherungstragern übermittelt.\n——t\n"
            + "Anmeldung (Beschaftigungsbeginn) zum 24.02.2025\nGrund der Abgabe 10\nStornierung Nein\nübermittelt am 07.03.2025\n"
            + "Betr-Nr. Arbeitgeber 11223344\nBetr-Nr. Einzugsstelle ~ 15027365 Techniker Krankenkasse\n"
            + "Beitragsgruppe AV 1 voller Beitrag\nFamilienname Muster\n";
    ArchiveConfig c = config();
    assertEquals("07 Arbeit/Lohnabrechnungen/2025 | 2025-03 Meldebescheinigung Sozialversicherung.pdf", filed(c, t, false));
    // Arbeitgeber steht nur als Betriebsnummer drauf: einmal eintragen, dann kennt ihn die App
    assertTrue(SenderNames.learnMarks(c, "Musterfirma", t));
    assertEquals(
        "07 Arbeit/Lohnabrechnungen/2025 | 2025-03 Meldebescheinigung Sozialversicherung Musterfirma.pdf", filed(c, t, false));
  }

  @Test
  public void fahrzeugbrief() {
    String t =
        "Europäische Gemeinschaft\nBundesrepublik Deutschland CD) B\ni Zulassungsbescheinigung Teil Ii\n(F ahrzeugbrief)\n"
            + "CaneTencTBOTO sa perwerpaupen = Nios 1 Paris dene Sulacioh: Parte 11.2 Osvidtent o registra — Cast IH Registreringsat test. Del II /\n"
            + "Registracijas apliecba. Il. dala / Registracijos liudijimas. It dalis / For engedély, II. Rösz 7 Certifikat ta' Registrazzjoni. It-ll Parti /\n"
            + "Diese Bescheinigung nic cht im Fahrzeug aufbewahren!\nMU ST123 E\nMuster\nfl (1) | Area ddr Vorhalter\n33 a Musterweg 16\n"
            + "heihiguna wird n nig cht als. Eigentümer des Fahrzeugs ausgewiesen.\n<= Nur zur Nutzung des Sicherheitscodes\n"
            + "im internetbasierten Zulassungsver-\n\"XY001234 unbeschädigt gültig. ;\n; — HS\n1 KL\nCFDGEAXO\n"
            + "SKODA OCTAVIA CO E-HYBRID180\nSERT {E)\n{Fahrzeug-Identifizierungsnummer als Barcode)\nGRAU - GEL\n06.08.2025\nN 12.03.2021\n";
    assertEquals("03 Auto/Skoda Octavia RS/Kauf & Zulassung | 2025-08-06 Fahrzeugbrief Skoda Octavia.pdf", filed(config(), t, false));
  }

  @Test
  public void kuendigungDerKfzVersicherung() {
    String t =
        "Allianz\nAllianz\nVersicherungs-Aktiengesellschaft\nallianz.de\nAllianz Versicherung + 12340 Musterstadt Besucheradresse:\n"
            + "Frau Hauptverwaltung:\nKim Muster Musterstraße 55\n12345 Musterstadt Vertragsservice:\n. Datum 24.11.2024\n"
            + "— Versicherungsschein zur Kraftfahrtversicherung ig =\n- Mitglieds-/Kundennummer: P 11 222 333-4\n"
            + "Versicherungsscheinnummer: V 11 222 333/444\nfir Fahrzeug: MU-ST 123\nRechnungsnummer: R 111 222 333 4\n"
            + "Ausfertigungsgrund: Vertragsaufhebung\n"
            + "Schade, dass Sie Ihre Kraftfahrtversicherung kündigen. Selbstverständlich respektieren wir Ihre\n"
            + "Entscheidung und bestätigen Ihnen die Kündigung zum 01.01.2025 0 Uhr.\nVersicherungsumfang:\n"
            + "Der Vertrag für die Kfz-Haftpflichtversicherung endete in der Schadenfreiheitsklasse S\n~ Beitragsrechnung\n"
            + "Erstattung fiir die Zeit vom 01.01.2025 bis 01.04.2025:\n";
    assertEquals("05 Versicherungen/Kfz | 2024-11-24 Kündigung Kfz-Versicherung Allianz.pdf", filed(config(), t, false));
    // ohne Kuendigung bleibt die Ueberschrift, ohne Lesefehler am Ende
    assertEquals(
        "05 Versicherungen/Kfz | 2024-11-24 Versicherungsschein zur Kraftfahrtversicherung Allianz.pdf",
        filed(config(), t.replaceAll("Ausfertigungsgrund.*\\n|Schade.*\\n|Entscheidung.*\\n", ""), false));
  }

  @Test
  public void zahnarztrechnung() {
    String t =
        "Zahnärztliche Gemeinschaftspraxis Dr. Maria Linde & Max Reuter\nAmtsstraße 2 — 12345 Musterstadt\nTelefon: 01234/300834\n"
            + "Herrn Fax: 01234/66525\nAlex Muster Mail:\nMusterweg 16 info@zahnarzt -musterdorf.de\n12345 Musterstadt\nRECHNUNG\n"
            + "Rechnungsnummer: 12345-011968 Rechnungsdatum: 19.10.2026\nAbschlagnummer: Steuernummer: 00000/00000\n"
            + "Behandelte Person: Alex Muster\nGeburtsdatum: 01.02.1990\nDatum Region Nr. Leistungsbeschreibung/Auslagen Bgr. Faktor Anz.\n"
            + "19.10.26 17-28,38-48 1040 Professionelle Zahnreinigung 1) 277.831\nZwischensumme Honorar\nRechnungsbetrag\n"
            + "Bitte begleichen Sie den Rechnungsbetrag bis spätestens 02.11.2026.\n19.10.2026\nRechnung 12345-011968\n"
            + "Gesamtkosten: EUR 135,16\nDie Kosten teilen sich auf in:\nzahnärztliches Honorar EUR 135,16 _\nUberweisungsbetrag: EUR 135,16\n";
    assertEquals("06 Gesundheit | 2026-10-19 Zahnarztrechnung Zahnreinigung Praxis Linde Reuter.pdf", filed(config(), t, false));
    Classifier.Result r = read(t);
    assertEquals("135,16 €", r.amount);
    assertEquals("Rechnung", r.docType);
    assertEquals(LocalDate.of(2026, 11, 2), r.dueDate);
  }

  @Test
  public void blasserKassenbon() {
    String t =
        "® Mode--Miller\nKarl Miller Gabiica.'G\n12345 Musterstadt\nUSt.-I6. Nr. DE 111 64) 709\nVerkatt\n22.11.2025 14418130\n"
            + "Kassiors Denzel, N, .\nBetrag EUR\n03 He-Hose i 139,50\nGeiser, N.\n04 Anderung 9,0\n| ©) He-Sakko 204,50\n| Geiser, H.\n"
            + "O7 derung 19,50\nBrutto: 372,80\n372,00\nBezahltı 372,00\nZurück: 0,00\n| Unbar bezahlt: 372,00\nTSE-Transaktion: 120319 *\n";
    String got = filed(config(), t, true);
    assertTrue(got, got.startsWith("10 Einkäufe & Garantien | 2025-11-22 Kassenbon Sakko Hose"));
    assertEquals("372,00 €", read(t).amount);
    // Fast nichts gelesen, aber das Blatt ist ein schmaler Streifen: trotzdem ein Kassenbon
    got = filed(config(), "Karl Mild\nVer kauf\n22.11.2025 14:18:30\n111/401\nHe-Hoze I\nGeiser, Hr\nHe-Sakko\n", true);
    assertTrue(got, got.startsWith("10 Einkäufe & Garantien | 2025-11-22 Kassenbon Hose Sakko"));
  }

  @Test
  public void quittungVomAmt() {
    String t =
        "E* Musterstadt\nBürgeramt * Postfach 2543 + 12345 Musterstadt\nHerrn\nAlex Muster\nMusterweg 16\n12345 Musterstadt\nQuittung\n&\n"
            + "ischereischein Lebenszeit 10 Jahre\nBiirgeramt\nBlirgeramt\nAuskunft erteilt:\nGebäude:\nDatum:\nFrau Beispiel\nAmtsplatz 22\n"
            + "28.05.2025\ngegeben\nne\n8509\nTechnische Sicher!\nEinzelpreis Gesamtpreis MwSt\n140,00 € 140,00 € 0%\n, 140,00 €\n140,00 €\n0,00 €\n"
            + "MwSt% MwSt Netto Brutto\n0 0,00€ 140,00 €\n";
    assertEquals("11 Freizeit/Angeln | 2025-05-28 Quittung Fischereischein Bürgeramt.pdf", filed(config(), t, false));
    assertEquals("140,00 €", read(t).amount);
  }

  @Test
  public void kassenbonMitMehrerenArtikeln() {
    String t =
        "\"id\ning\nFachversand Beispiel GmbH\n5.03.2025 18:27:25\nBeleg 0001-37869\nServicepauschale fur Unterfitt 2,50 EUR A\n"
            + "Dajwa J-Braid X8 Chartreuse A 20,80 EUR A\n160x 0,13 EUR\nDaiwa 23 FUEGO Spinnrolle 84,98 EUR A\n"
            + "avage Gear SG2 Fast Game Spi 52,50 EUR A\nSumme: 160,78 EUR\nMehrwertsteueranteil in EUR:\nNetto MwSt Brutto\n"
            + "@ 0: 135,11 25,67 160,78\nVerifoneZvt Visa\nKarte comdirect Debit\nTerminal-ID 54217129\nVertragsnummer 2100007202\n"
            + "Beleg bitte aufbewahren!\nTSE-Seriennummer :\nFachversand Beispiel GmbH\nAm Muster 1\n12345 Musterstadt\n";
    ArchiveConfig c = config();
    assertEquals("10 Einkäufe & Garantien | 2025-03-05 Kassenbon Angelausrüstung Fachversand Beispiel.pdf", filed(c, t, true));
    Classifier.Result r = read(t);
    assertEquals("160,78 €", r.amount);
    assertEquals("Spinnrolle", r.items.get(0)); // teuerster zuerst, zum Antippen
    SenderNames.learn(c, "Angelparadies", "Fachversand Beispiel GmbH");
    assertEquals("10 Einkäufe & Garantien | 2025-03-05 Kassenbon Angelausrüstung Angelparadies.pdf", filed(c, t, true));
  }

  @Test
  public void lesefehler() {
    assertEquals("Bescheid für 2025 über Einkommensteuer, Zuschlag", ReadFix.line("Bescheid fiir 2025 über Ei n komme ns t e u e r, Zuschlag"));
    assertEquals("Einkommensteuer,", ReadFix.line("E i n k o m m e n s t e u e r,"));
    assertEquals("Festsetzung", ReadFix.line("F e s t s e t z u n g"));
    assertEquals("Zulassungsbescheinigung Teil II", ReadFix.line("i Zulassungsbescheinigung Teil Ii"));
    assertEquals("Versicherungsschein zur Kraftfahrtversicherung", ReadFix.line("— Versicherungsschein zur Kraftfahrtversicherung ig ="));
    // Normaler Text bleibt, wie er ist
    for (String s :
        Arrays.asList(
            "Der Zug fährt um 8 Uhr ab", "a) Die Miete beträgt 500,00 €", "* 01.02.1990 in Musterstadt", "Haus A B C", "1 x 2 x 3 cm",
            "Wir sind zu dir in den Garten", "Kunden-Nr.: 12 345 678 90", "Betrag = 5,00 €")) {
      assertEquals(s, ReadFix.line(s));
    }
  }

  @Test
  public void namensmuster() {
    LocalDate d = LocalDate.of(2026, 11, 24);
    String s = ArchiveConfig.DEFAULT_SCHEME;
    assertEquals("2026-11 Lohnabrechnung Musterfirma.pdf", NameScheme.render(s, d, "", "Musterfirma GmbH", "Lohnabrechnung November 2026"));
    assertEquals("2026-11-24 Strom 2025 Stadtwerke.pdf", NameScheme.render(s, d, "", "Stadtwerke", "Strom 2025"));
    assertEquals("2026-11-24 Rechnung Stadtwerke.pdf", NameScheme.render(s, d, "", "Stadtwerke", "Rechnung Stadtwerke")); // nicht doppelt
    assertEquals("2026-11-24 Zeugnis Realschule Klasse 9.pdf", NameScheme.render(s, d, "", "Beispielschule", "Zeugnis Realschule Klasse 9"));
    // eigenes Schema: genau wie eingestellt
    assertEquals(
        "2026-11-24 Musterfirma GmbH Lohnabrechnung November 2026.pdf",
        NameScheme.render("{datum} {absender} {betreff}", d, "", "Musterfirma GmbH", "Lohnabrechnung November 2026"));
  }

  @Test
  public void markeNurWennSonstNichtsDaIst() {
    assertEquals("", read("Liebe Gäste,\nwir freuen uns auf euch.\nBitte überweist an die Sparkasse.\n").sender);
    assertEquals("Muster Mobil GmbH", read("Muster Mobil GmbH\nZahlung per comdirect möglich\nRechnung\nDatum 01.12.2026\n").sender);
    assertNull(read("Ein Zettel ohne Datum").date);
  }
}
