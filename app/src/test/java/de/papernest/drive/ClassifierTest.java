package de.papernest.drive;

import static org.junit.Assert.assertEquals;

import java.time.LocalDate;
import org.junit.Test;

public class ClassifierTest {

  @Test
  public void stromrechnung() {
    String txt =
        "Stadtwerke Mühlenstadt GmbH · Musterstraße 6 · 12345 Mühlenstadt\n"
            + "Herrn\nAlex Muster\nMusterweg 3\n12345 Musterstadt\n"
            + "Kundennummer: 4711-22\nRechnungsnummer: RE-2026-00123\nDatum: 03.12.2026\n"
            + "Stromabrechnung 2026\nSehr geehrter Herr Muster,\n"
            + "Rechnungsbetrag 1.234,56 €\nZahlbar bis 20. Dezember 2026\n";
    Classifier.Result r =
        Classifier.analyze(txt, LocalDate.of(2026, 12, 12), new String[] {"Alex Muster", "Kim"});
    assertEquals(LocalDate.of(2026, 12, 3), r.date);
    assertEquals("Stadtwerke Mühlenstadt GmbH", r.sender);
    assertEquals("Stromabrechnung 2026", r.subject);
    assertEquals("1.234,56 €", r.amount);
    assertEquals("02 Wohnen", r.category);
    assertEquals("Rechnung", r.docType);
    assertEquals("RE-2026-00123", r.invoiceNumber);
    assertEquals("4711-22", r.customerNumber);
    assertEquals(LocalDate.of(2026, 12, 20), r.dueDate);
    assertEquals(0, r.profileIndex);
  }

  @Test
  public void kassenbon() {
    String bon = "IKEA Deutschland GmbH & Co. KG\nKassenbon\n12.11.26 14:33\nSUMME EUR 89,90\n";
    Classifier.Result r = Classifier.analyze(bon, LocalDate.of(2026, 12, 12), new String[] {"", ""});
    assertEquals(LocalDate.of(2026, 11, 12), r.date);
    assertEquals("09 Einkäufe", r.category);
    assertEquals("Kassenbon", r.docType);
    assertEquals("89,90 €", r.amount);
  }

  @Test
  public void dateiname() {
    assertEquals(
        "2026-12-03 Stadtwerke Stromabrechnung.pdf",
        Classifier.fileName(LocalDate.of(2026, 12, 3), "Stadtwerke", "Stromabrechnung"));
    assertEquals("2026-12-03.pdf", Classifier.fileName(LocalDate.of(2026, 12, 3), "", ""));
    assertEquals("Mein Brief.pdf", Classifier.manualFileName("Mein/Brief.pdf"));
  }

  @Test
  public void fristenWerdenErkannt() {
    LocalDate today = LocalDate.of(2026, 12, 14);
    String[] p = {"Alex", "Kim"};
    Classifier.Result r =
        Classifier.analyze("Rechnungsdatum 03.12.2026\nBitte innerhalb von 14 Tagen überweisen.", today, p);
    assertEquals(LocalDate.of(2026, 12, 17), r.dueDate);
    r = Classifier.analyze("Datum 02.12.2026\nEinspruch bis 02.01.2027 möglich", today, p);
    assertEquals(LocalDate.of(2027, 1, 2), r.dueDate);
    r = Classifier.analyze("Datum: 05.12.2026\nBitte bis spätestens 31. Januar 2027 antworten", today, p);
    assertEquals(LocalDate.of(2027, 1, 31), r.dueDate);
    r = Classifier.analyze("Datum: 01.12.2026\nBetrag wird per SEPA-Lastschrift abgebucht. Fällig am 15.12.2026", today, p);
    assertEquals(LocalDate.of(2026, 12, 15), r.dueDate);
    org.junit.Assert.assertTrue(r.directDebit);
  }

  @Test
  public void geburtsdatumIstKeinDokumentdatum() {
    LocalDate today = LocalDate.of(2026, 12, 17);
    String[] p = {"Alex", "Kim"};
    // "Geburtsdatum" enthaelt "datum", darf aber nicht als Datumsfeld zaehlen
    Classifier.Result r =
        Classifier.analyze(
            "AOK Musterland\nVersicherter: Alex Muster\nGeburtsdatum: 01.01.1990\n"
                + "Musterstadt, 10.12.2026\nIhre Mitgliedsbescheinigung",
            today,
            p);
    assertEquals(LocalDate.of(2026, 12, 10), r.date);
    // "geb." direkt vor dem Datum, kein anderes Datum: lieber nichts als das Geburtsdatum
    r = Classifier.analyze("Herr Alex Muster, geb. 01.01.1990\nBescheinigung", today, p);
    assertEquals(null, r.date);
    assertEquals(0, r.dates.size());
  }

  @Test
  public void neuesDatumVorAltem() {
    LocalDate today = LocalDate.of(2026, 12, 17);
    String[] p = {"Alex"};
    // ohne "Datum": das erste Datum der letzten 13 Monate, nicht der alte Vertragsbeginn
    Classifier.Result r =
        Classifier.analyze(
            "Vertragsbeginn 01.04.2019\nBeitragsanpassung zum 01.01.2027\nMusterstadt 28.11.2026", today, p);
    assertEquals(LocalDate.of(2026, 11, 28), r.date);
    assertEquals(2, r.dates.size()); // 2027 liegt in der Zukunft
    // gelernte Daten werden uebergangen
    java.util.Set<LocalDate> ignore = new java.util.HashSet<>();
    ignore.add(LocalDate.of(2026, 11, 28));
    r = Classifier.analyze("Musterstadt 28.11.2026\nSchreiben vom 02.12.2026", today, p, ignore);
    assertEquals(LocalDate.of(2026, 12, 2), r.date);
  }
}
