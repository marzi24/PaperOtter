package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Standardregelwerk: Format der Daten, Erkennung, Ordner und Lernen. Alle Schreiben sind erfunden. */
public class RulebookTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

  private static Classifier.Result read(String text) {
    return Classifier.analyze(text, TODAY, new String[] {"Alex"}, null, null);
  }

  /** Kopf, Anschrift, Datum, Titel, Text – wie ein echter Brief. */
  private static String letter(String sender, String title, String body) {
    return sender + "\nMusterstraße 1 · 12345 Musterstadt\nHerrn\nAlex Muster\nMusterweg 3\n12345 Musterstadt\n"
        + "Datum: 05.12.2026\n" + title + "\nSehr geehrter Herr Muster,\n" + body
        + "\nMit freundlichen Grüßen\nIBAN DE00 0000 0000 0000 0000 00\n";
  }

  @Test
  public void datenSindGueltig() {
    Set<String> names = new HashSet<>();
    List<String> types = Arrays.asList(ArchiveConfig.DEFAULT_TYPES.split("[|]"));
    for (Rulebook.Kind k : Rulebook.kinds()) {
      assertTrue("doppelt: " + k.name, names.add(k.name));
      assertTrue(k.name + ": Typ " + k.type, types.contains(k.type) || k.type.equals("Angebot") || k.type.equals("Lohnabrechnung"));
      assertTrue(k.name + ": Thema", k.topic == -1 || k.topic >= 1 && k.topic <= 11);
      for (String f : k.folders) assertEquals(k.name + ": Ordnerwort", FilingRules.fold(f), f);
    }
    assertTrue(Rulebook.kinds().size() >= 100);
    assertTrue(Rulebook.senders().size() >= 200);
  }

  @Test
  public void dokumentartenWerdenErkannt() {
    String[][] cases = {
      {"Stadtwerke Musterstadt GmbH", "Ihre Stromrechnung 2025", "Verbrauch 2.100 kWh, Zählerstand neu 12345, Arbeitspreis, Grundpreis", "Stromabrechnung", "Rechnung"},
      {"Stadtwerke Musterstadt GmbH", "Jahresabrechnung Gas", "Abrechnungszeitraum 01.01.2025 - 31.12.2025, Brennwert, Zustandszahl", "Gasabrechnung", "Rechnung"},
      {"Hausverwaltung Beispiel GmbH", "Betriebskostenabrechnung 2025", "Umlageschlüssel, Grundsteuer, Vorauszahlungen", "Nebenkostenabrechnung", "Rechnung"},
      {"Messdienst Beispiel GmbH", "Heizkostenabrechnung", "Heizkostenverteiler, Grundkosten, Verbrauchskosten", "Heizkostenabrechnung", "Rechnung"},
      {"Muster Mobil GmbH", "Ihre Mobilfunk-Rechnung für Dezember 2026", "Rechnungsnummer 4711, Tarif, Datenvolumen", "Telefonrechnung", "Rechnung"},
      {"ARD ZDF Deutschlandradio Beitragsservice", "Zahlung der Rundfunkbeiträge", "Beitragsnummer 123 456 789", "Rundfunkbeitrag", "Rechnung"},
      {"XYZ Versicherung AG", "Versicherungsschein zur Kraftfahrtversicherung", "Schadenfreiheitsklasse SF 5, Teilkasko, Typklasse, Rechnungsnummer 123", "Kfz-Versicherung", "Vertrag"},
      {"XYZ Versicherung AG", "Versicherungsschein zur Hausratversicherung", "Einbruchdiebstahl, Leitungswasser", "Hausratversicherung", "Vertrag"},
      {"XYZ Versicherung AG", "Versicherungsschein zur Rechtsschutzversicherung", "Privat-Rechtsschutz, Selbstbeteiligung", "Rechtsschutzversicherung", "Vertrag"},
      {"XYZ Versicherung AG", "Beitragsrechnung 2027", "Versicherungsnummer 12-34, Versicherungsteuer", "Versicherungsbeitrag", "Rechnung"},
      {"XYZ Krankenkasse", "Mitgliedsbescheinigung", "Versichertennummer A123, Pflegeversicherung", "Krankenkasse Mitgliedschaft", "Bescheinigung"},
      {"Dr. med. Erika Beispiel", "Privatrechnung", "GOÄ Ziffer 5, Faktor 2,3, Diagnose", "Arztrechnung", "Rechnung"},
      {"Klinikum Musterstadt", "Entlassungsbrief", "Diagnosen, Anamnese, Therapie, Patient", "Arztbrief", "Brief"},
      {"Musterfirma Technik GmbH", "Entgeltabrechnung für November 2026", "Steuerklasse 1, Personalnummer 1, Auszahlungsbetrag 2.500,00", "Lohnabrechnung", "Lohnabrechnung"},
      {"Musterfirma Technik GmbH", "Ausdruck der elektronischen Lohnsteuerbescheinigung für 2025", "eTIN, Bruttoarbeitslohn", "Lohnsteuerbescheinigung", "Bescheinigung"},
      {"Musterfirma Technik GmbH", "Meldebescheinigung zur Sozialversicherung", "Beitragsgruppe, Personengruppe", "Meldebescheinigung Sozialversicherung", "Bescheinigung"},
      {"Musterfirma Technik GmbH", "Arbeitsvertrag", "Probezeit, Urlaubsanspruch, Arbeitgeber, Vergütung", "Arbeitsvertrag", "Vertrag"},
      {"Musterfirma Technik GmbH", "Zwischenzeugnis", "stets zu unserer vollsten Zufriedenheit", "Arbeitszeugnis", "Bescheinigung"},
      {"Finanzamt Musterstadt", "Bescheid für 2025 über Einkommensteuer und Solidaritätszuschlag", "Festgesetzt werden, zu versteuerndes Einkommen", "Einkommensteuerbescheid", "Bescheinigung"},
      {"Hauptzollamt Musterstadt", "Bescheid über Kraftfahrzeugsteuer", "amtliches Kennzeichen XX-AB 123", "Kfz-Steuer", "Bescheinigung"},
      {"Stadt Musterstadt", "Verwarnung mit Verwarnungsgeld", "Ordnungswidrigkeit, Tatzeit, Tatort", "Bußgeldbescheid", "Bescheinigung"},
      {"Stadt Musterstadt", "Anmeldung der Eheschließung", "Standesamt, Namensführung", "Anmeldung Eheschließung", "Bescheinigung"},
      {"Musterbank AG", "Kontoauszug Nr. 11", "Alter Saldo 1.000,00, neuer Saldo 900,00", "Kontoauszug", "Allgemeines Dokument"},
      {"Musterbank AG", "Kreditkartenabrechnung", "Kartennummer, Verfügungsrahmen, Mastercard", "Kreditkartenabrechnung", "Rechnung"},
      {"Musterbroker AG", "Wertpapierabrechnung Kauf", "ISIN DE0001234567, Ausführungskurs", "Wertpapierabrechnung", "Allgemeines Dokument"},
      {"Musterbank AG", "Jahressteuerbescheinigung 2025", "Kapitalerträge, Sparer-Pauschbetrag", "Jahressteuerbescheinigung", "Bescheinigung"},
      {"Deutsche Rentenversicherung", "Ihre Renteninformation", "Entgeltpunkte, Regelaltersrente", "Renteninformation", "Allgemeines Dokument"},
      {"Autohaus Beispiel GmbH", "Werkstattrechnung", "Kennzeichen, Kilometerstand 45.000, Inspektion, Ölwechsel", "Werkstattrechnung", "Rechnung"},
      {"Prüfstelle Beispiel GmbH", "Untersuchungsbericht", "Hauptuntersuchung nach § 29 StVZO, ohne festgestellte Mängel, nächste HU", "Hauptuntersuchung", "Bescheinigung"},
      {"Hochschule Musterstadt", "Immatrikulationsbescheinigung", "Matrikelnummer, Fachsemester", "Immatrikulationsbescheinigung", "Bescheinigung"},
      {"Hochschule Musterstadt", "Notenspiegel", "ECTS, Modul, Matrikelnummer", "Notenspiegel", "Bescheinigung"},
      {"Beispiel Reisen GmbH", "Buchungsbestätigung", "Anreise 01.07.2027, Abreise 08.07.2027, Doppelzimmer", "Hotelbuchung", "Bescheinigung"},
      {"Beispiel Versand GmbH", "Zahlungserinnerung", "Mahngebühr 5,00, offener Betrag 49,90 EUR", "Mahnung", "Rechnung"},
      {"Partyservice Beispiel GmbH", "Angebot AG77", "Gerne bieten wir Ihnen an, unverbindlich", "Angebot", "Angebot"},
      {"Vermieter Beispiel", "Wohnraummietvertrag", "Kaltmiete 800,00 EUR, Kaution, Mietbeginn", "Mietvertrag", "Vertrag"},
      {"Vermieter Beispiel", "Mieterhöhungsverlangen", "ortsübliche Vergleichsmiete, Mietspiegel", "Mieterhöhung", "Brief"},
    };
    List<String> wrong = new ArrayList<>();
    for (String[] c : cases) {
      Classifier.Result r = read(letter(c[0], c[1], c[2]));
      String kind = r.kind == null ? "-" : r.kind.name;
      if (!kind.equals(c[3]) || !r.docType.equals(c[4])) wrong.add(c[1] + " -> " + kind + "/" + r.docType);
    }
    assertEquals(new ArrayList<String>(), wrong);
  }

  @Test
  public void normaleRechnungBleibtRechnung() {
    Classifier.Result r =
        read(letter("Beispielhandel GmbH", "Rechnung Nr. 4711", "Pos. 1 Regal 49,90 €\nGesamtbetrag 49,90 €\nDiese Rechnung ersetzt keine Garantiekarte. Bitte beachten Sie unser Angebot."));
    assertNull(r.kind == null ? null : r.kind.name);
    assertEquals("Rechnung", r.docType);
    assertEquals("49,90 €", r.amount);
  }

  @Test
  public void ueberschriftSchlaegtZufallstreffer() {
    // Saalmiete mit "Check-in", "Gäste", "Übernachtung": Vertrag, keine Hotelbuchung
    Classifier.Result r =
        read("Nutzungsvertrag Festsaal\nSeehof GmbH\nCheck-in am Vortag, Check-out am Folgetag\nAnreise der Gäste, Übernachtung, Unterkunft\n");
    assertEquals("Vertrag", r.docType);
    assertNull(r.kind);
  }

  @Test
  public void betreffMitZeitraum() {
    String text = letter("Stadtwerke Musterstadt GmbH", "Ihre Stromrechnung", "Abrechnungszeitraum 01.10.2024 - 30.09.2025\nkWh, Zählerstand");
    assertEquals("Stromabrechnung 2025", read(text).subject);
    assertEquals("Lohnabrechnung November 2026", read("Musterfirma GmbH\nEntgeltabrechnung für November 2026\nSteuerklasse 1\nPersonalnummer 5\n").subject);
    assertEquals("Einkommensteuerbescheid 2024", read(letter("Finanzamt Musterstadt", "Bescheid für 2024 über Einkommensteuer", "zu versteuerndes Einkommen")).subject);
    LocalDate p = LocalDate.of(2025, 11, 30);
    assertEquals("Strom {jahr}", Rulebook.template("Strom 2025", p, TODAY));
    assertEquals("Gehalt {monat} {jahr}", Rulebook.template("Gehalt November 2025", p, TODAY));
    assertEquals("", Rulebook.template("Vertrag 4711", p, TODAY));
    assertEquals("Gehalt März 2027", Rulebook.fill("Gehalt {monat} {jahr}", LocalDate.of(2027, 3, 31)));
  }

  @Test
  public void bekannteAbsender() {
    assertEquals("HUK24", Rulebook.shortName("HUK24 AG"));
    assertEquals("HUK-COBURG", Rulebook.shortName("HUK-COBURG Versicherungsgruppe"));
    assertEquals("Telekom", Rulebook.shortName("Telekom Deutschland GmbH"));
    assertEquals("Finanzamt Musterstadt", Rulebook.shortName("Finanzamt Musterstadt"));
    assertEquals("Kreissparkasse Musterstadt", Rulebook.shortName("Kreissparkasse Musterstadt"));
    assertEquals("Beispiel GmbH", Rulebook.shortName("Beispiel GmbH"));
    // Name nur als Logo, aber Internet-Adresse im Text
    assertEquals("Vodafone", read("Hallo Alex,\ndein Vertrag\nwww.vodafone.de\n").sender);
  }

  // ------------------------------------------------------------------ Ordner und Lernen

  private static ArchiveConfig config(String... folders) {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    c.categories.clear();
    ArchiveConfig.Item top = null;
    for (String f : folders) {
      boolean sub = f.startsWith(">");
      ArchiveConfig.Item it = new ArchiveConfig.Item(ArchiveConfig.newId(), sub ? f.substring(1) : f, null);
      if (sub) it.parent = top.id;
      else top = it;
      c.categories.add(it);
    }
    return c;
  }

  private static final String[] FOLDERS = {
    "00 Eingang", "02 Wohnen", ">Nebenkosten", ">Wohnung & Mietvertrag", "03 Auto", "04 Finanzen",
    ">Banken & Depot", ">Rente", "05 Versicherungen", ">Haftpflicht & Hausrat", ">Kfz", ">Sonstige",
    "07 Arbeit", ">Lohnabrechnungen", ">Verträge & Zeugnisse", "09 Steuern & Behörden", ">Steuererklärung"
  };

  private static Filing.Decision decide(ArchiveConfig c, SenderRules rules, String text) {
    Classifier.Result r = Classifier.analyze(text, TODAY, null, null, c, rules.offKinds());
    return Filing.decide(c, rules, c.categories, r, r.sender, r.sender, r.subject, text, r.docType);
  }

  @Test
  public void passenderOrdner() {
    ArchiveConfig c = config(FOLDERS);
    SenderRules none = new SenderRules();
    String[][] cases = {
      {"Ihre Stromrechnung 2025", "kWh, Zählerstand, Arbeitspreis", "Nebenkosten"},
      {"Wohnraummietvertrag", "Kaltmiete, Kaution", "Wohnung & Mietvertrag"},
      {"Versicherungsschein zur Kraftfahrtversicherung", "Teilkasko, Kennzeichen", "Kfz"},
      {"Versicherungsschein zur Hausratversicherung", "Einbruchdiebstahl", "Haftpflicht & Hausrat"},
      {"Versicherungsschein zur Rechtsschutzversicherung", "Privat-Rechtsschutz", "Sonstige"},
      {"Entgeltabrechnung für November 2026", "Steuerklasse, Personalnummer", "Lohnabrechnungen"},
      {"Arbeitsvertrag", "Probezeit, Arbeitgeber", "Verträge & Zeugnisse"},
      {"Bescheid für 2025 über Einkommensteuer", "zu versteuerndes Einkommen", "Steuererklärung"},
      {"Ihre Renteninformation", "Entgeltpunkte", "Rente"},
      {"Werkstattrechnung", "Kennzeichen, Ölwechsel, Kilometerstand", "03 Auto"},
    };
    List<String> wrong = new ArrayList<>();
    for (String[] x : cases) {
      Filing.Decision d = decide(c, none, letter("Beispiel GmbH", x[0], x[1]));
      String f = d.folder == null ? "-" : d.folder.name;
      if (!f.equals(x[2])) wrong.add(x[0] + " -> " + f);
    }
    assertEquals(new ArrayList<String>(), wrong);
  }

  @Test
  public void lerntAusKorrekturen() {
    ArchiveConfig c = config(FOLDERS);
    SenderRules rules = new SenderRules();
    String strom = letter("Stadtwerke Musterstadt GmbH", "Ihre Stromrechnung 2025", "kWh, Zählerstand, Arbeitspreis");
    Rulebook.Kind kind = Rulebook.byName("Stromabrechnung");
    ArchiveConfig.Item auto = ArchiveConfig.byName(c.categories, "03 Auto"); // absichtlich ungewoehnlich
    String brief = ArchiveConfig.byName(c.types, "Brief").id;
    rules.learnKind("Stadtwerke Musterstadt GmbH", kind, "", auto.id, auto.name, brief, "Strom {jahr}", "2026-12-22T10:00:00Z");
    rules = SenderRules.parse(rules.toJson()); // uebersteht Speichern
    Filing.Decision d = decide(c, rules, strom);
    assertEquals("03 Auto", d.folder.name);
    assertEquals(brief, d.typeId);
    assertEquals("Strom {jahr}", d.subjectTemplate);
    // anderer Anbieter: gleiche Dokumentart, gelernter Ordner
    assertEquals("03 Auto", decide(c, rules, strom.replace("Stadtwerke Musterstadt", "Beispielstrom")).folder.name);
    // anderes Schreiben desselben Absenders bleibt unberuehrt
    assertEquals("Wohnung & Mietvertrag", decide(c, rules, letter("Stadtwerke Musterstadt GmbH", "Wohnraummietvertrag", "Kaltmiete, Kaution")).folder.name);
    // von Hand gewaehlt geht vor und wird nicht ueberschrieben
    ArchiveConfig.Item wohnen = ArchiveConfig.byName(c.categories, "02 Wohnen");
    rules.setKindFolder("Stromabrechnung", wohnen.id, "", "2026-12-22T11:00:00Z");
    rules.learnKind("Drittfirma", kind, "", auto.id, auto.name, "", "", "2026-12-22T12:00:00Z");
    assertEquals("02 Wohnen", Filing.target(c, rules, kind).name);
    // ausgeschaltet
    rules.setKindOff("Stromabrechnung", true, "2026-12-22T13:00:00Z");
    Classifier.Result r = Classifier.analyze(strom, TODAY, null, null, c, rules.offKinds());
    assertTrue(r.kind == null || !r.kind.name.equals("Stromabrechnung"));
  }

  @Test
  public void regelNurAufAbsenderBlockiertNicht() {
    ArchiveConfig c = config(FOLDERS);
    FilingRules.Rule rule = new FilingRules.Rule();
    rule.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, "XYZ Versicherung"));
    rule.categoryId = ArchiveConfig.byName(c.categories, "Haftpflicht & Hausrat").id;
    rule.typeId = ArchiveConfig.byName(c.types, "Rechnung").id;
    FilingRules.add(c, rule);
    SenderRules none = new SenderRules();
    Filing.Decision d = decide(c, none, letter("XYZ Versicherung AG", "Versicherungsschein zur Haftpflichtversicherung", "Personenschäden"));
    assertEquals("Haftpflicht & Hausrat", d.folder.name);
    assertNotNull(d.rule);
    assertEquals("", d.typeId); // nicht "Rechnung"
    // Ordner ist fuer andere Versicherungen da
    assertEquals("Kfz", decide(c, none, letter("XYZ Versicherung AG", "Versicherungsschein zur Kraftfahrtversicherung", "Teilkasko")).folder.name);
    assertEquals("Sonstige", decide(c, none, letter("XYZ Versicherung AG", "Versicherungsschein zur Rechtsschutzversicherung", "Privat-Rechtsschutz")).folder.name);
    // Regel mit Dokumentart
    FilingRules.Rule exact = new FilingRules.Rule();
    exact.conditions.add(new FilingRules.Condition(FilingRules.F_KIND, "Kfz-Versicherung, Kfz-Steuer"));
    exact.categoryId = ArchiveConfig.byName(c.categories, "03 Auto").id;
    FilingRules.add(c, exact);
    assertEquals("03 Auto", decide(c, none, letter("XYZ Versicherung AG", "Versicherungsschein zur Kraftfahrtversicherung", "Teilkasko")).folder.name);
  }

  @Test
  public void ordnerNachAbsenderWirdNichtVerallgemeinert() {
    ArchiveConfig c = config("04 Finanzen", ">Musterbank", ">Banken & Depot");
    SenderRules rules = new SenderRules();
    ArchiveConfig.Item f = ArchiveConfig.byName(c.categories, "Musterbank");
    Rulebook.Kind kind = Rulebook.byName("Kontoauszug");
    rules.learnKind("Musterbank AG", kind, "", f.id, f.name, "", "", "2026-12-22T10:00:00Z");
    assertNotNull(rules.findKind("Musterbank AG", "Kontoauszug"));
    assertNull(rules.findKind(SenderRules.ANY, "Kontoauszug"));
    assertEquals("Banken & Depot", decide(c, rules, letter("Andere Bank AG", "Kontoauszug Nr. 3", "Alter Saldo, neuer Saldo")).folder.name);
  }

  @Test
  public void zweiHandysFuehrenZusammen() {
    SenderRules a = new SenderRules();
    SenderRules b = new SenderRules();
    Rulebook.Kind k = Rulebook.byName("Kfz-Steuer");
    a.learnKind("Amt", k, "", "alt", "Alt", "", "", "2026-12-01T10:00:00Z");
    b.learnKind("Amt", k, "", "neu", "Neu", "", "", "2026-12-02T10:00:00Z");
    SenderRules m = SenderRules.merge(a, b);
    assertEquals("neu", m.findKind("Amt", "Kfz-Steuer").categoryId);
    assertTrue(SenderRules.merge(b, a).sameAs(m));
  }
}
