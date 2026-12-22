package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import org.junit.Test;

/** Typische Schreiben (alle erfunden) und was in den Feldern stehen soll. */
public class ErkennungTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

  private static Classifier.Result read(String text) {
    return read(text, null);
  }

  private static Classifier.Result read(String text, ArchiveConfig c) {
    return Classifier.analyze(text, TODAY, new String[] {"Alex"}, null, c);
  }

  private static ArchiveConfig config(String... folders) {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    c.categories.clear();
    ArchiveConfig.Item top = null;
    for (String f : folders) {
      boolean sub = f.startsWith(">");
      ArchiveConfig.Item it =
          new ArchiveConfig.Item(ArchiveConfig.newId(), sub ? f.substring(1) : f, null);
      if (sub) it.parent = top.id;
      else top = it;
      c.categories.add(it);
    }
    return c;
  }

  private static final String POLICE =
      "XYZ Versicherung • 12340 Musterstadt\n"
          + "Vorstand: Bankverbindung: Registergericht: Amtsgericht Musterstadt HRB 1234\n"
          + "Erika Beispiel IBAN: DE00 0000 0000 0000 0000 00 Umsatzsteuer-Ident.Nr. DE111222333\n"
          + "Frau\nKim Muster\nMusterweg 3\n12345 Musterstadt\nXYZ-Versicherung AG\nxyz-beispiel.de\n"
          + "Datum 11.03.2024\nVersicherungsschein zur Haftpflichtversicherung\n"
          + "Mitglieds-/Kundennummer: P 11 222 333-4\nVersicherungsscheinnummer: V 11 222 333/444\n"
          + "Rechnungsnummer: R 111 222 333 4\nVersicherungsbeginn: 12.03.2024 0 Uhr\n"
          + "Versicherungsablauf: 31.12.2024 24 Uhr\n"
          + "Selbstbeteiligung von 300,00 EUR vereinbart\n"
          + "Halbjahresbeitrag: 17,50 EUR\nHalbjahresbeitrag für Vertrag einschl. Versicherungsteuer: 110,50 EUR\n"
          + "Der Beitrag wird per SEPA-Lastschrift eingezogen.\n"
          + "Zur nächsten Hauptfälligkeit am 01.01.2025 erhalten Sie eine Folgebeitragsrechnung.\n"
          + "Sie können Ihre Vertragserklärung innerhalb einer Frist von 14 Tagen widerrufen.\n"
          + "Versicherungsschein-Nr.: V 11 222 333/444 Rechnungs-Nr.: R 111 222 333 4 Seite 2\n";

  @Test
  public void versicherungsscheinIstKeineRechnung() {
    Classifier.Result r = read(POLICE);
    assertEquals("Vertrag", r.docType);
    assertTrue(r.typeSure);
    assertEquals("Versicherungsschein zur Haftpflichtversicherung", r.subject);
    assertEquals("XYZ Versicherung", r.sender);
    assertEquals("05 Versicherungen", r.category);
    assertEquals(LocalDate.of(2024, 3, 11), r.date);
    assertEquals("110,50 €", r.amount); // nicht die Selbstbeteiligung
    assertEquals("R 111 222 333 4", r.invoiceNumber); // ohne "Seite 2"
    assertEquals("P 11 222 333-4", r.customerNumber);
    assertEquals("V 11 222 333/444", r.reference);
    assertNull(r.dueDate); // Hauptfälligkeit und Widerrufsfrist sind keine Zahlungsfrist
    assertTrue(r.directDebit);
  }

  @Test
  public void angebotMitSpaltensatz() {
    Classifier.Result r =
        read(
            "Zur Linde GmbH\nMusterstraße 7\n12345 Musterstadt\nTel.: 01234/5678\ninfo@linde-beispiel.de\n"
                + "Angebot AG1234\nAnlass: Sommerfest\nDatum: SA, 08.07.2028\n"
                + "Gerne bieten wir Ihnen für Ihre Veranstaltung am 08.07.2028 an:\n"
                + "1 Buffet 75 Personen 60,00 4.500,00\nZwischensumme 4.500,00\n"
                + "Angebotsnr.:\nKundennr.:\nDatum:\ngültig bis:\nAG1234\n10099\n09.11.2026\n23.11.2026\n"
                + "Volksbank Musterstadt\nIBAN: DE00 0000 0000 0000 0000 00\n"
                + "Gesamtbetrag* 7.140,00\n* Im Gesamtbetrag von 7.140,00 € sind USt 7 % (467,10 € auf Netto\n"
                + "Bei Angebotsannahme werden 50% fällig. Hierfür\nerhalten Sie eine gesonderte Rechnung.\n");
    assertEquals("Angebot", r.docType);
    assertEquals("Angebot", r.subject);
    assertEquals("AG1234", r.reference);
    assertEquals("10099", r.customerNumber); // nicht "Datum"
    assertEquals(LocalDate.of(2026, 11, 9), r.date); // nicht das Datum der Feier
    assertEquals("7.140,00 €", r.amount);
    assertNull(r.dueDate);
  }

  @Test
  public void bedingungenMitStand() {
    Classifier.Result r =
        read(
            "1\nALLGEMEINE GESCHÄFTSBEDINGUNGEN DER SEEHOF GMBH (KURZ „SEEHOF GMBH “)\n"
                + "FÜR VERANSTALTUNGEN (STAND: DEZEMBER 2025)\n1 GELTUNGSBEREICH\n"
                + "der SEEHOF GMBH zur Durchführung von\nBankett- und Veranstaltungsräumen\n"
                + "Rechnungen der SEEHOF GMBH ohne Fälligkeitsdatum sind binnen 10 Tagen nach\n"
                + "Zugang der Rechnung zur Zahlung fällig. Mahngebühr von 20,00 €\n");
    assertEquals("Allgemeines Dokument", r.docType);
    assertTrue(r.typeSure);
    assertEquals("AGB", r.subject);
    assertEquals("Seehof GmbH", r.sender);
    assertEquals(LocalDate.of(2025, 12, 1), r.date);
    assertNull(r.dueDate);
    assertEquals("", r.amount);
    assertEquals("00 Eingang", r.category); // "Bankett" ist keine Bank
  }

  @Test
  public void vertragMitInhaltsverzeichnis() {
    Classifier.Result r =
        read(
            "Nutzungsvertrag Seesaal _ Stand Dez 2026\n>> EVENTS\nInhaltsverzeichnis\n"
                + "§ 1 Vertragsgegenstand ........ 3\n§ 2 Vertragsdauer ........ 3\n"
                + "1. Der Veranstalter mietet den Saal von der\nSeehof GmbH [die Betreiberin].\n"
                + "Leistungen in Rechnung gestellt.\nEine Haftpflichtversicherung ist abzuschließen.\n");
    assertEquals("Vertrag", r.docType);
    assertEquals("Nutzungsvertrag Seesaal", r.subject);
    assertEquals("Seehof GmbH", r.sender);
    assertEquals(LocalDate.of(2026, 12, 1), r.date);
  }

  @Test
  public void geburtsdatumMitOrt() {
    Classifier.Result r =
        read(
            "Antrag für eine Kreditkarte\nder Musterbank GmbH & Co KG (nachfolgend „Bank“ genannt)\n"
                + "Darlehensgeber: Musterbank GmbH & Co KG, Musterstraße 1, 12345 Musterstadt\n"
                + "Vertriebspartner: 1234 Vergleich Karten und Konten GmbH\nAntragsnummer: 12300000\n"
                + "Name: Alex Muster Geburtsname:\nStraße: Musterweg 1 Geburtsdatum/-ort: 01.01.1990 in Musterstadt\n"
                + "Verfügungsrahmen: 2.000,00 EUR\nmit Frist von 14 Tagen widerrufen\n");
    assertNull(r.date);
    assertNull(r.dueDate);
    assertEquals("Musterbank GmbH & Co KG", r.sender);
    assertEquals("Vertrag", r.docType);
    assertEquals("Antrag für eine Kreditkarte", r.subject);
    assertEquals("12300000", r.reference);
    assertEquals("", r.amount);
  }

  @Test
  public void handwerkerrechnung() {
    Classifier.Result r =
        read(
            "Mustermann Haustechnik GmbH\nHauptstr. 5 · 12345 Musterstadt · www.haustechnik-beispiel.de\n"
                + "Herrn\nAlex Muster\nMusterweg 3\n12345 Musterstadt\n"
                + "Rechnung Nr. 2026-0815\nRechnungsdatum: 01.12.2026\nLeistungszeitraum: 24.11.2026\n"
                + "Unser Angebot vom 03.11.2026\nSehr geehrter Herr Muster,\n"
                + "Summe netto 200,00 €\nzzgl. 19 % MwSt. 38,00 €\nGesamtbetrag 238,00 €\n"
                + "Zahlbar innerhalb von 10 Tagen ohne Abzug.\nMit freundlichen Grüßen\n"
                + "Sparkasse Musterstadt IBAN DE00 0000 0000 0000 0000 00\n");
    assertEquals("Rechnung", r.docType);
    assertTrue(r.typeSure);
    assertEquals("Mustermann Haustechnik GmbH", r.sender);
    assertEquals("2026-0815", r.invoiceNumber);
    assertEquals("238,00 €", r.amount);
    assertEquals(LocalDate.of(2026, 12, 1), r.date);
    assertEquals(LocalDate.of(2026, 12, 11), r.dueDate);
  }

  @Test
  public void briefDerEineRechnungErwaehnt() {
    Classifier.Result r =
        read(
            "Stadtwerke Musterstadt\nHerrn Alex Muster\nMusterstadt, 10.12.2026\n"
                + "Ihre Anfrage zum Zählerwechsel\nSehr geehrter Herr Muster,\n"
                + "der Zähler wird getauscht. Die nächste Rechnung erhalten Sie wie gewohnt.\n"
                + "Rückfragen bitte mit Ihrer Rechnungsnummer.\nMit freundlichen Grüßen\n");
    assertEquals("Brief", r.docType);
    assertEquals("Ihre Anfrage zum Zählerwechsel", r.subject);
    assertEquals("Stadtwerke Musterstadt", r.sender);
    assertEquals(LocalDate.of(2026, 12, 10), r.date);
    assertEquals("", r.amount);
  }

  @Test
  public void bescheinigungUndBescheid() {
    Classifier.Result r =
        read(
            "Finanzamt Musterstadt\nHerrn Alex Muster\nSteuernummer 12345/67890\nDatum 01.12.2026\n"
                + "Bescheid für 2025 über Einkommensteuer\nFestgesetzt wird 1.200,00 €\n"
                + "Einspruch innerhalb eines Monats möglich\n");
    assertEquals("Bescheinigung", r.docType);
    assertEquals("Finanzamt Musterstadt", r.sender);
    assertEquals("10 Behörden und Steuern", r.category);
    assertEquals("Einkommensteuerbescheid 2025", r.subject);
    r = read("Hochschule Musterstadt\nImmatrikulationsbescheinigung\nWintersemester 2026/27\nMusterstadt, den 01.10.2026\n");
    assertEquals("Bescheinigung", r.docType);
    assertEquals("Immatrikulationsbescheinigung", r.subject);
    assertEquals(LocalDate.of(2026, 10, 1), r.date);
  }

  @Test
  public void bekannterAbsenderNurImText() {
    ArchiveConfig c = config("00 Eingang");
    SenderNames.learn(c, "Lindenhof", "Zur Linde GmbH");
    String mappe = "Ihr feiert.\nWir kümmern uns.\nLindenhof Selection\nca. 30–50 € pro Person\n";
    assertEquals("Lindenhof", read(mappe, c).sender);
    assertEquals("", read(mappe).sender);
    // einmal falsch als Rechnung gespeichert: kommt nicht wieder
    assertFalse(read(mappe, c).acceptsLearnedType("Rechnung"));
    assertTrue(read(mappe, c).acceptsLearnedType("Vertrag"));
    assertFalse(read(POLICE).acceptsLearnedType("Rechnung")); // Typ ist eindeutig
    assertTrue(read("").acceptsLearnedType("Rechnung")); // kein Text: Gelerntes gilt
    assertEquals("", read(mappe, c).amount);
  }

  @Test
  public void merkmaleErkennenDenAbsender() {
    ArchiveConfig c = config("00 Eingang");
    assertTrue(SenderNames.learnMarks(c, "XYZ", POLICE));
    assertFalse(SenderNames.learnMarks(c, "XYZ", POLICE)); // nichts Neues
    assertEquals(Arrays.asList("DE111222333", "xyz-beispiel.de"), SenderNames.marks(c.senders.get(0)));
    // anderer Brief, Name schlecht gelesen, aber dieselbe USt-IdNr.
    String other = "X7Z Vers1cherung\nUSt-IdNr. DE 111 222 333\nBeitragsanpassung\n";
    assertEquals("XYZ", read(other, c).sender);
    // Korrektur: die Merkmale wandern zum neuen Absender
    assertTrue(SenderNames.learnMarks(c, "Anders", other));
    assertEquals("Anders", read(other, c).sender);
    // Mail-Anbieter und IBAN sind keine Merkmale
    assertEquals(0, SenderNames.marksIn("x@gmx.de y@outlook.de DE12 3456 7890 1234 5678 90").size());
    // bleibt beim Speichern erhalten
    assertEquals(1, SenderNames.marks(copy(c).senders.get(1)).size());
  }

  private static ArchiveConfig copy(ArchiveConfig c) {
    return c.copy();
  }

  @Test
  public void ordnerDuerfenAndersHeissen() {
    ArchiveConfig c =
        config("00 Eingang", "04 Finanzen", ">Musterbank", "05 Versicherungen", ">Haftpflicht & Hausrat", ">Kfz", "07 Arbeit");
    assertEquals("Haftpflicht & Hausrat", folder(c, "05 Versicherungen", "Versicherungsschein zur Haftpflichtversicherung"));
    assertEquals("05 Versicherungen", folder(c, "05 Versicherungen", "Rechtsschutz"));
    assertEquals("04 Finanzen", folder(c, "04 Banken und Geldanlagen", "Kontoauszug"));
    assertEquals("Musterbank", FolderGuess.senderFolder(c, c.categories, "Musterbank GmbH & Co KG").name);
    assertEquals("07 Arbeit", folder(c, "07 Beruf", ""));
    assertEquals("00 Eingang", folder(c, "00 Eingang", ""));
    assertNull(FolderGuess.guess(c, c.categories, "08 Bildung", "", null));
  }

  private static String folder(ArchiveConfig c, String category, String subject) {
    return FolderGuess.guess(c, c.categories, category, subject, null).folder.name;
  }

  @Test
  public void betreffAusDateiname() {
    assertEquals("Infomappe Festsaal", Classifier.titleFromFileName("Infomappe_Festsaal (1).pdf", ""));
    assertEquals("Preisliste Sommer", Classifier.titleFromFileName("2026-10-05 Lindenhof Preisliste Sommer.pdf", "Lindenhof"));
    assertEquals("", Classifier.titleFromFileName("Scan_0001.pdf", ""));
    assertEquals("", Classifier.titleFromFileName("a3f9c2d17b.pdf", ""));
    assertEquals("", Classifier.titleFromFileName("import.pdf", ""));
  }

  @Test
  public void lohnabrechnung() {
    Classifier.Result r =
        read(
            "Musterfirma Technik GmbH\nEntgeltabrechnung für November 2026\nPersonalnummer 00123\n"
                + "Geburtsdatum 01.01.1990\nGesamt-Brutto 4.000,00\nAuszahlungsbetrag 2.500,00\nKrankenkasse AOK Musterland\n");
    assertEquals("Lohnabrechnung", r.docType);
    assertEquals("Musterfirma Technik GmbH", r.sender);
    assertEquals("Lohnabrechnung November 2026", r.subject);
    assertEquals(LocalDate.of(2026, 11, 30), r.date);
    assertEquals("2.500,00 €", r.amount);
    assertEquals("07 Beruf", r.category);
  }

  @Test
  public void bonArztUndMobilfunk() {
    Classifier.Result r =
        read("SUPERMARKT MUSTER\nMusterstr. 1\n12345 Musterstadt\nBrot 2,99 A\nSUMME EUR 4,18\ngirocard\n20.12.26 17:44 Bon-Nr. 4711\n");
    assertEquals("Kassenbon", r.docType);
    assertEquals("Supermarkt Muster", r.sender);
    assertEquals("4,18 €", r.amount);
    r = read("Dr. med. Erika Beispiel\nMusterstr. 9, 12345 Musterstadt\nHerrn\nDr. Alex Muster\nMusterstadt, den 02.12.2026\nArztbrief\nSehr geehrter Herr Muster,\n");
    assertEquals("Dr. med. Erika Beispiel", r.sender);
    assertEquals("Arztbrief", r.subject);
    r =
        read(
            "Muster Mobil GmbH, 12345 Musterstadt\nHerrn\nAlex Muster\nDatum 03.12.2026\nSeite 1 von 3\n"
                + "Kundennummer 12 345 678 90\nRechnungsnummer 77 1234 5678 9012\n"
                + "Ihre Mobilfunk-Rechnung für Dezember 2026\nGuten Tag Herr Muster,\nRechnungsbetrag 39,95 €\n");
    assertEquals("Telefonrechnung Dezember 2026", r.subject);
    assertEquals("77 1234 5678 9012", r.invoiceNumber);
    assertEquals("12 345 678 90", r.customerNumber);
  }

  @Test
  public void firmennamen() {
    assertEquals(Arrays.asList("Musterbank GmbH & Co KG"), Classifier.companies("genannt) der Musterbank GmbH & Co KG (nachfolgend"));
    assertEquals(Arrays.asList("Müller & Söhne KG"), Classifier.companies("Müller & Söhne KG"));
    assertEquals(Arrays.asList("Beispiel AG"), Classifier.companies("Geschäftsbedingungen von Beispiel AG"));
    assertEquals(0, Classifier.companies("Sehr geehrte Damen und Herren").size());
  }
}
