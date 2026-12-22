package de.papernest.drive;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest aus dem erkannten Text Vorschlaege fuer Datum, Absender, Betreff, Betrag, Kategorie,
 * Dokumenttyp und Profil. Reine Java-Logik ohne Android, damit sie sich leicht testen laesst.
 * Die Regeln und Stichwortlisten stammen aus PaperNest 0.2.1.
 */
public final class Classifier {

  public static final String[] CATEGORIES = {
    "00 Eingang",
    "01 Persönliches",
    "02 Wohnen",
    "03 Mobilität",
    "04 Banken und Geldanlagen",
    "05 Versicherungen",
    "06 Gesundheit",
    "07 Beruf",
    "08 Bildung",
    "09 Einkäufe",
    "10 Behörden und Steuern",
    "11 Sonstiges"
  };

  public static final String[] DOC_TYPES = {
    "Rechnung",
    "Brief",
    "Kassenbon",
    "Vertrag",
    "Bescheinigung",
    "Ausdruck",
    "Allgemeines Dokument",
    "Notizen",
    "Manuskript",
    "Zusammenfassung",
    "Übungen",
    "Lösungen",
    "Vorlesungsunterlagen",
    "Klausur",
    "Lernunterlagen"
  };

  /** Ergebnis der Auswertung. Leere Felder = nichts erkannt. */
  public static final class Result {
    public LocalDate date;
    public String sender = "";
    public String subject = "";
    public String amount = "";
    public String category = CATEGORIES[0];
    public String docType = "Allgemeines Dokument";
    public String invoiceNumber = "";
    public String customerNumber = "";
    public LocalDate dueDate;
    /** Alle plausiblen Daten im Text (ohne Geburtsdaten), in Lesereihenfolge, hoechstens 6. */
    public List<LocalDate> dates = new ArrayList<>();
    /** Lastschrift erkannt: Frist ist nur zur Info, nichts zu ueberweisen. */
    public boolean directDebit;
    /** Index des erkannten Profils (0 = erstes, 1 = zweites, 2 = Haushalt) oder -1. */
    public int profileIndex = -1;
  }

  // Stichwoerter je Kategorie (Index in CATEGORIES). Reihenfolge = Vorrang bei Gleichstand.
  private static final Object[][] CATEGORY_RULES = {
    {7, "arbeitgeber|arbeitsvertrag|gehaltsabrechnung|lohnabrechnung|arbeitszeugnis|entgeltabrechnung"},
    {10, "finanzamt|steuerbescheid|einkommensteuer|stadtverwaltung|bürgeramt|landratsamt|bundesagentur|jobcenter|amtsgericht|behörde|steuererklärung"},
    {6, "krankenkasse|krankenversicherung|arztpraxis|gesundheit|zahnarzt|klinikum|apotheke|aok|barmer|patient"},
    {5, "versicherung|allianz|haftpflicht|versicherungspolice|schadenfall|insurance"},
    {4, "sparkasse|bank(?!verbindung|daten|leitzahl)|volksbank|kontoauszug|girokonto|depot|kreditkarte|darlehen"},
    {3, "adac|bmw|tüv|fahrzeug|kfz|deutsche bahn|autohaus"},
    {2, "stadtwerke|vodafone|telekom|miete|mietvertrag|nebenkosten|betriebskosten|hausverwaltung|energie|strom|gasversorgung|wasserverbrauch|internetanschluss|stromabrechnung"},
    {9, "ikea|bestellung|bestellnummer|lieferung|kassenbon|versand|amazon|online-shop"},
    {8, "universität|hochschule|schule|studium|studierende|immatrikulation|übungsblatt|university"},
  };

  private static final Object[][] TYPE_RULES = {
    {"Kassenbon", "kassenbon|bon-nr|bonnummer|rückgeld|gegeben bar|ec-cash|kartenzahlung|summe eur"},
    {"Rechnung", "rechnung|invoice|rechnungsbetrag|rechnungsnummer"},
    {"Vertrag", "vertrag\\b|vertragsnummer|vereinbarung|vertragsbedingungen"},
    {"Bescheinigung", "bescheinigung|bestätigung|nachweis|zertifikat|bescheid\\b"},
    {"Klausur", "klausur"},
    {"Lösungen", "lösungen|musterlösung|lösungsvorschlag"},
    {"Übungen", "übungsblatt|übungsaufgabe|übung \\d"},
    {"Vorlesungsunterlagen", "vorlesung|foliensatz|skript"},
    {"Brief", "sehr geehrte|mit freundlichen grüßen|mit freundlichem gruß|liebe |lieber "},
  };

  private static final String MONTHS =
      "jan(?:uar|uary)?|feb(?:ruar|ruary)?|märz|maerz|mar(?:ch)?|apr(?:il)?|mai|may|jun[ie]?|jul[iy]?"
          + "|aug(?:ust)?|sept?(?:ember)?|okt(?:ober)?|oct(?:ober)?|nov(?:ember)?|dez(?:ember)?|dec(?:ember)?";

  private static final Pattern DATE_NUMERIC =
      Pattern.compile("(?<![0-9])([0-3]?[0-9])[./-]([01]?[0-9])[./-]((?:19|20)?[0-9]{2})(?![0-9])");
  private static final Pattern DATE_ISO =
      Pattern.compile("(?<![0-9])((?:19|20)[0-9]{2})-([01][0-9])-([0-3][0-9])(?![0-9])");
  private static final Pattern DATE_WORDS =
      Pattern.compile(
          "(?iu)(?<![0-9])([0-3]?[0-9])\\.?\\s*(" + MONTHS + ")\\.?\\s+((?:19|20)[0-9]{2})(?![0-9])");
  private static final Pattern DATE_LABEL =
      Pattern.compile(
          "(?iu)((?<!\\p{L})(?:datum|date|rechnungsdatum|ausstellungsdatum|briefdatum)|, den)\\s*[:.\\-]?\\s*$");
  /** "Datum" als eigenes Wort ("Geburtsdatum", "Leistungsdatum" zaehlen nicht). */
  private static final Pattern DATE_WORD =
      Pattern.compile(
          "(?iu)(?<!\\p{L})(?:datum|date|rechnungsdatum|ausstellungsdatum|briefdatum)(?!\\p{L})|, den");
  /** Steht direkt vor einem Datum: Geburtsdatum o. ae., also kein Dokumentdatum. */
  private static final Pattern BIRTH_BEFORE =
      Pattern.compile(
          "(?iu)(?:geb\\.|geboren|geburts\\p{L}*|geb\\.?-?datum|\\*)\\s*(?:am|den)?\\s*[:.\\-]?\\s*$");

  private static final Pattern AMOUNT =
      Pattern.compile(
          "(?i)(?:gesamtbetrag|rechnungsbetrag|zu zahlen|endbetrag|summe|total)[^0-9]{0,20}([0-9.]+,[0-9]{2})");
  private static final Pattern AMOUNT_EUR =
      Pattern.compile("(?i)([0-9]{1,3}(?:\\.[0-9]{3})*,[0-9]{2})\\s*(?:€|eur)");

  private static final Pattern SENDER_LABEL =
      Pattern.compile("(?iu)^\\s*(?:absender|from|sender|von)\\s*:\\s*(.+)$");
  private static final Pattern ORG =
      Pattern.compile(
          "(?iu).*\\b(gmbh|kg|ag|gbr|ohg|e\\.v|ltd|inc|finanzamt|stadtverwaltung|landratsamt|stadtwerke"
              + "|universität|hochschule|sparkasse|krankenkasse|versicherung|jobcenter|amtsgericht|adac"
              + "|ikea|allianz|vodafone|deutsche bank|bmw|tüv|telekom|volksbank|aok|barmer)\\b.*");
  private static final Pattern ADDRESSY =
      Pattern.compile(
          "(?iu).*(straße|strasse|str\\.|@|www\\.|\\d{5}|rechnungsnummer|kundennummer|telefon|tel\\.|fax|iban|bic).*");
  private static final Pattern RECIPIENT =
      Pattern.compile("(?iu)^(an|herrn?|frau|familie|empfänger|to)( .*|$)");
  private static final Pattern SALUTATION =
      Pattern.compile("(?iu)^(sehr geehrte|liebe[rs]?\\b|hallo\\b|guten tag|dear\\b).*");
  private static final Pattern SUBJECT_LABEL =
      Pattern.compile("(?iu)^\\s*(?:betreff|betr\\.|betrifft|re|subject)\\s*[:.]\\s*(.+)$");
  private static final Pattern SENDER_SPLIT =
      Pattern.compile(" *[·•|▪*] *|, | - |(?i) postfach ");

  private static final Pattern INVOICE_NO =
      Pattern.compile(
          "(?iu)(?:rechnungs-?\\s?(?:nummer|nr\\.?)|rechnung nr\\.?|invoice (?:no\\.?|number))\\s*[:#.]?\\s*([A-Z0-9][A-Z0-9\\-/]{2,})");
  private static final Pattern CUSTOMER_NO =
      Pattern.compile(
          "(?iu)(?:kunden-?\\s?(?:nummer|nr\\.?)|kd\\.?-?nr\\.?|customer (?:no\\.?|number))\\s*[:#.]?\\s*([A-Z0-9][A-Z0-9\\-/]{2,})");
  private static final Pattern DUE =
      Pattern.compile(
          "(?iu)(?:fällig(?:keit|keitsdatum)?(?: am| zum| bis)?|zahlbar (?:bis|am|zum)|zahlungsziel|zahlungsfrist"
              + "|frist(?:ende|ablauf)?|spätestens(?: am| bis(?: zum)?| zum)?|bis spätestens|bitte bis(?: zum)?"
              + "|überweisen sie (?:den betrag )?bis(?: zum)?|einspruch bis|antwort bis|due date|payable by)"
              + "[^0-9\\n]{0,25}");
  /** "zahlbar innerhalb von 14 Tagen" o. ae. (relativ zum Dokumentdatum). */
  private static final Pattern DUE_DAYS =
      Pattern.compile("(?iu)(?:innerhalb(?: von)?|binnen|within)\\s+(\\d{1,3})\\s+(?:tagen|tage|days)");
  /** Hinweise auf Lastschrift: dann muss man nichts ueberweisen. */
  private static final Pattern DIRECT_DEBIT =
      Pattern.compile(
          "(?iu)(lastschrift|wird (?:der betrag |dieser betrag )?(?:von ihrem konto )?(?:abgebucht|eingezogen)|abbuchung erfolgt|sepa-mandat|mandatsreferenz)");

  private Classifier() {}

  /**
   * Wertet den Text aus.
   *
   * @param text erkannter Text, Zeilen mit \n getrennt
   * @param today heutiges Datum (Daten in der Zukunft werden ignoriert, ausser Faelligkeiten)
   * @param profileNames Namen der Profile in der Reihenfolge der Profil-Indizes
   */
  public static Result analyze(String text, LocalDate today, String[] profileNames) {
    return analyze(text, today, profileNames, null);
  }

  /** Wie oben, mit gelernten Daten, die nie Dokumentdatum sind (z. B. Geburtsdaten). */
  public static Result analyze(
      String text, LocalDate today, String[] profileNames, java.util.Set<LocalDate> ignoreDates) {
    Result r = new Result();
    if (text == null) text = "";
    String lower = text.toLowerCase(Locale.GERMAN);
    List<String> lines = cleanLines(text);

    r.category = CATEGORIES[detectCategory(lower)];
    r.docType = detectType(lower);
    r.date = detectDate(lines, today, ignoreDates);
    r.dates = allDates(lines, today, ignoreDates, 6);
    r.amount = detectAmount(text);
    r.sender = detectSender(lines);
    r.subject = detectSubject(lines);
    r.invoiceNumber = firstGroup(INVOICE_NO, text);
    r.customerNumber = firstGroup(CUSTOMER_NO, text);
    r.directDebit = DIRECT_DEBIT.matcher(text).find();
    r.dueDate = detectDue(text, r.date);
    r.profileIndex = detectProfile(lower, profileNames);

    // Mehrere Rechnungsmerkmale, aber Kategorie unklar: Einkauf ist die beste Vermutung
    if (r.category.equals(CATEGORIES[0]) && r.docType.equals("Kassenbon")) {
      r.category = CATEGORIES[9];
    }
    return r;
  }

  static List<String> cleanLines(String text) {
    List<String> out = new ArrayList<>();
    for (String l : text.split("\\r?\\n")) {
      String t = l.trim().replaceAll("\\s+", " ");
      if (!t.isEmpty()) out.add(t);
    }
    return out;
  }

  static int detectCategory(String lower) {
    int best = 0;
    int bestScore = 0;
    for (Object[] rule : CATEGORY_RULES) {
      Matcher m = Pattern.compile("(?iu)(" + rule[1] + ")").matcher(lower);
      int score = 0;
      while (m.find()) score++;
      if (score > bestScore) {
        bestScore = score;
        best = (Integer) rule[0];
      }
    }
    return best;
  }

  static String detectType(String lower) {
    for (Object[] rule : TYPE_RULES) {
      if (Pattern.compile("(?iu)(" + rule[1] + ")").matcher(lower).find()) {
        return (String) rule[0];
      }
    }
    return "Allgemeines Dokument";
  }

  /** Erstes gueltiges Datum in einem Textstueck oder null. */
  static LocalDate parseFirstDate(String s, LocalDate notAfter) {
    List<LocalDate> all = parseDates(s, notAfter, null, false);
    return all.isEmpty() ? null : all.get(0);
  }

  /**
   * Alle gueltigen Daten in einem Textstueck, in Lesereihenfolge.
   *
   * @param ignore Daten, die nie Dokumentdatum sind (gelernt), oder null
   * @param skipBirth Daten hinter "geb.", "Geburtsdatum" usw. ueberspringen
   */
  static List<LocalDate> parseDates(
      String s, LocalDate notAfter, java.util.Set<LocalDate> ignore, boolean skipBirth) {
    List<LocalDate> out = new ArrayList<>();
    List<int[]> found = new ArrayList<>(); // {position, y, m, d}
    Matcher m = DATE_ISO.matcher(s);
    while (m.find()) {
      found.add(new int[] {m.start(), toInt(m.group(1)), toInt(m.group(2)), toInt(m.group(3))});
    }
    m = DATE_NUMERIC.matcher(s);
    while (m.find()) {
      int y = toInt(m.group(3));
      if (m.group(3).length() == 2) y += 2000;
      found.add(new int[] {m.start(), y, toInt(m.group(2)), toInt(m.group(1))});
    }
    m = DATE_WORDS.matcher(s);
    while (m.find()) {
      found.add(new int[] {m.start(), toInt(m.group(3)), monthOf(m.group(2)), toInt(m.group(1))});
    }
    found.sort((a, b) -> Integer.compare(a[0], b[0]));
    for (int[] f : found) {
      LocalDate d = safeDate(f[1], f[2], f[3]);
      if (d == null) continue;
      if (d.getYear() < 1990) continue;
      if (notAfter != null && d.isAfter(notAfter)) continue;
      if (ignore != null && ignore.contains(d)) continue;
      if (skipBirth && BIRTH_BEFORE.matcher(s.substring(Math.max(0, f[0] - 30), f[0])).find()) continue;
      out.add(d);
    }
    return out;
  }

  static LocalDate detectDate(List<String> lines, LocalDate today) {
    return detectDate(lines, today, null);
  }

  /**
   * Dokumentdatum: 1. hinter "Datum", ", den" usw. (auch Folgezeile), 2. sonst das erste Datum der
   * letzten 13 Monate, 3. sonst das erste plausible. Geburtsdaten und gelernte Daten zaehlen nie.
   */
  static LocalDate detectDate(List<String> lines, LocalDate today, java.util.Set<LocalDate> ignore) {
    LocalDate limit = today == null ? null : today.plusDays(1);
    for (int i = 0; i < lines.size(); i++) {
      String l = lines.get(i);
      Matcher m = DATE_WORD.matcher(l);
      if (m.find()) {
        List<LocalDate> d = parseDates(l.substring(m.end()), limit, ignore, true);
        if (d.isEmpty() && DATE_LABEL.matcher(l).find() && i + 1 < lines.size()) {
          d = parseDates(lines.get(i + 1), limit, ignore, true);
        }
        if (!d.isEmpty()) return d.get(0);
      }
    }
    List<LocalDate> all = allDates(lines, today, ignore, 50);
    if (today != null) {
      for (LocalDate d : all) if (!d.isBefore(today.minusMonths(13))) return d;
    }
    return all.isEmpty() ? null : all.get(0);
  }

  /** Alle plausiblen Daten (ohne Geburtsdaten und gelernte), Lesereihenfolge, ohne Doppelte. */
  static List<LocalDate> allDates(
      List<String> lines, LocalDate today, java.util.Set<LocalDate> ignore, int max) {
    LocalDate limit = today == null ? null : today.plusDays(1);
    List<LocalDate> out = new ArrayList<>();
    for (String l : lines) {
      for (LocalDate d : parseDates(l, limit, ignore, true)) {
        if (!out.contains(d)) out.add(d);
        if (out.size() >= max) return out;
      }
    }
    return out;
  }

  static LocalDate detectDue(String text) {
    return detectDue(text, null);
  }

  /**
   * Frist im Text: Datum hinter "zahlbar bis", "fällig am", "Frist", "spätestens" usw. oder
   * "innerhalb von N Tagen" (ab Dokumentdatum). Daten vor dem Dokumentdatum werden uebergangen.
   */
  static LocalDate detectDue(String text, LocalDate docDate) {
    Matcher m = DUE.matcher(text);
    while (m.find()) {
      int end = Math.min(text.length(), m.end() + 30);
      LocalDate d = parseFirstDate(text.substring(m.end(), end), null);
      if (d != null && (docDate == null || !d.isBefore(docDate))) return d;
    }
    if (docDate != null) {
      Matcher r = DUE_DAYS.matcher(text);
      if (r.find()) {
        int days = toInt(r.group(1));
        if (days > 0 && days <= 120) return docDate.plusDays(days);
      }
    }
    return null;
  }

  static String detectAmount(String text) {
    Matcher m = AMOUNT.matcher(text);
    String last = null;
    while (m.find()) last = m.group(1);
    if (last != null) return normalizeAmount(last);
    // sonst der groesste Euro-Betrag
    m = AMOUNT_EUR.matcher(text);
    double best = -1;
    String bestText = "";
    while (m.find()) {
      double v = parseAmount(m.group(1));
      if (v > best) {
        best = v;
        bestText = m.group(1);
      }
    }
    return bestText.isEmpty() ? "" : normalizeAmount(bestText);
  }

  static String normalizeAmount(String s) {
    double v = parseAmount(s);
    if (v < 0) return "";
    return String.format(Locale.GERMANY, "%,.2f €", v);
  }

  static double parseAmount(String s) {
    try {
      return Double.parseDouble(s.replace(".", "").replace(",", "."));
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  static String detectSender(List<String> lines) {
    for (String l : lines) {
      Matcher m = SENDER_LABEL.matcher(l);
      if (m.find()) return tidySender(m.group(1));
    }
    int limit = Math.min(lines.size(), 20);
    for (int i = 0; i < limit; i++) {
      String l = lines.get(i);
      if (ORG.matcher(l).matches()) return tidySender(l);
    }
    return "";
  }

  static String tidySender(String s) {
    String first = SENDER_SPLIT.split(s, 2)[0].trim();
    // Rechtsformen bleiben, ueberzaehlige Satzzeichen weg
    first = first.replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}.)]+$", "");
    if (first.length() > 40) first = first.substring(0, 40).trim();
    return first;
  }

  static String detectSubject(List<String> lines) {
    for (String l : lines) {
      Matcher m = SUBJECT_LABEL.matcher(l);
      if (m.find()) return tidySubject(m.group(1));
    }
    // Briefe: Betreffzeile steht direkt ueber der Anrede
    for (int i = 0; i < lines.size(); i++) {
      if (SALUTATION.matcher(lines.get(i)).matches()) {
        for (int j = i - 1; j >= Math.max(0, i - 3); j--) {
          String c = lines.get(j);
          if (c.length() < 4) continue;
          if (ADDRESSY.matcher(c).matches() || RECIPIENT.matcher(c).matches()) continue;
          if (parseFirstDate(c, null) != null && c.length() < 30) continue;
          return tidySubject(c);
        }
        break;
      }
    }
    return "";
  }

  static String tidySubject(String s) {
    String t = s.trim().replaceAll("\\s+", " ");
    if (t.length() > 60) t = t.substring(0, 60).trim();
    return t;
  }

  static int detectProfile(String lower, String[] profileNames) {
    if (profileNames == null) return -1;
    int found = -1;
    for (int i = 0; i < profileNames.length && i < 2; i++) {
      String n = profileNames[i] == null ? "" : profileNames[i].trim().toLowerCase(Locale.GERMAN);
      if (n.length() < 2) continue;
      boolean hit = false;
      for (String part : n.split("\\s+")) {
        if (part.length() >= 3
            && Pattern.compile("(?iu)\\b" + Pattern.quote(part) + "\\b").matcher(lower).find()) {
          hit = true;
          break;
        }
      }
      if (hit) {
        if (found >= 0) return 2; // beide Namen kommen vor: Haushalt
        found = i;
      }
    }
    return found;
  }

  static String firstGroup(Pattern p, String text) {
    Matcher m = p.matcher(text);
    return m.find() ? m.group(1) : "";
  }

  private static int toInt(String s) {
    try {
      return Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private static LocalDate safeDate(int y, int m, int d) {
    try {
      return LocalDate.of(y, m, d);
    } catch (Exception e) {
      return null;
    }
  }

  static int monthOf(String word) {
    String w = word.toLowerCase(Locale.GERMAN);
    String[][] keys = {
      {"jan"}, {"feb"}, {"mär", "mae", "mar"}, {"apr"}, {"mai", "may"}, {"jun"},
      {"jul"}, {"aug"}, {"sep"}, {"okt", "oct"}, {"nov"}, {"dez", "dec"}
    };
    for (int i = 0; i < keys.length; i++) {
      for (String k : keys[i]) if (w.startsWith(k)) return i + 1;
    }
    return -1;
  }

  /**
   * Dateiname wie im Original: "Datum Absender Betreff.pdf", z. B.
   * "2026-12-03 Stadtwerke Stromabrechnung.pdf". Verbotene Zeichen werden entfernt.
   */
  public static String fileName(LocalDate date, String sender, String subject) {
    String d = date != null ? date.toString() : LocalDate.now().toString();
    String name =
        ArchiveConfig.clean(d + " " + (sender == null ? "" : sender) + " " + (subject == null ? "" : subject));
    return (name.isEmpty() ? d : name) + ".pdf";
  }

  /** Von Hand eingegebener Dateiname: bereinigen und ".pdf" sicherstellen. */
  public static String manualFileName(String input) {
    String n = ArchiveConfig.clean(input == null ? "" : input.replaceFirst("(?i)\\.pdf$", ""));
    return n.isEmpty() ? "" : n + ".pdf";
  }

  public static int indexOf(String[] values, String value) {
    int i = Arrays.asList(values).indexOf(value);
    return Math.max(i, 0);
  }
}
