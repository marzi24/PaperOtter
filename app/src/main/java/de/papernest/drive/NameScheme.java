package de.papernest.drive;

import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dateinamen nach einem Schema mit Platzhaltern, z. B. {@code "{datum} {typ} {absender} {betreff}"}
 * ergibt "2025-03-14 Kaufvertrag Fahrrad.pdf".
 *
 * <p>Ohne eigenes Schema gilt das Standardmuster (siehe {@link #standard}).
 *
 * <p>Leere Platzhalter fallen weg, doppelte Leerzeichen werden zusammengezogen. Verbotene Zeichen
 * werden wie bei Ordnernamen ersetzt.
 */
public final class NameScheme {

  /** Platzhalter und Beschreibung (fuer die Auswahl im Editor). */
  public static final String[][] PLACEHOLDERS = {
    {"{datum}", "Datum (2026-11-20)"},
    {"{monat}", "Monat (2026-11)"},
    {"{jahr}", "Jahr (2026)"},
    {"{typ}", "Dokumenttyp (Rechnung)"},
    {"{absender}", "Absender (Stadtwerke)"},
    {"{betreff}", "Objekt oder Betreff"},
  };

  /** Schnellauswahl fuer das Schema. */
  public static final String[] PRESETS = {
    ArchiveConfig.DEFAULT_SCHEME,
    "{datum} {absender} {betreff}",
    "{datum} {typ} {absender} {betreff}",
    "{monat} {typ} {absender}",
    "{jahr} {typ} {betreff}",
  };

  private NameScheme() {}

  /** Dateiname mit Endung ".pdf". */
  public static String render(
      String scheme, LocalDate date, String type, String sender, String subject) {
    LocalDate d = date != null ? date : LocalDate.now();
    String s = scheme == null || scheme.trim().isEmpty() ? ArchiveConfig.DEFAULT_SCHEME : scheme;
    if (s.trim().equals(ArchiveConfig.DEFAULT_SCHEME)) return standard(d, sender, subject);
    String iso = d.toString();
    String out = s;
    out = replace(out, "{datum}", iso);
    out = replace(out, "{monat}", iso.substring(0, 7));
    out = replace(out, "{jahr}", iso.substring(0, 4));
    out = replace(out, "{typ}", type);
    out = replace(out, "{absender}", sender);
    out = replace(out, "{betreff}", subject);
    String name = ArchiveConfig.clean(out);
    if (name.isEmpty()) name = iso;
    return name + ".pdf";
  }

  /** "Lohnabrechnung November 2026": Der Monat gehoert nach vorn. */
  private static final Pattern MONTHLY =
      Pattern.compile(
          "^(.*\\p{L}.*?) (Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember) ((?:19|20)\\d{2})$");
  /** Bei diesen Dokumenten sagt der Aussteller nichts; er bleibt in den Angaben suchbar. */
  private static final Pattern NO_SENDER =
      Pattern.compile("(?iu)^(?:zeugnis|halbjahreszeugnis|jahreszeugnis|fahrzeugbrief|fahrzeugschein|zulassungsbescheinigung)(?!\\p{L}).*");
  /** Zeugnis, Fahrzeugpapiere: kommen ohne Absender in den Namen. */
  static boolean withoutSender(String subject) {
    return subject != null && NO_SENDER.matcher(subject.trim()).matches();
  }

  private static final Pattern LEGAL_FORM =
      Pattern.compile("(?iu)[ ,]+(?:g?gmbh|mbh|ag|se|kg|kgaa|ohg|gbr|ug|e\\.\\s?v\\.|e\\.?g\\.?|a\\.\\s?g\\.)(?: ?& ?co\\.? ?(?:kg|kgaa|ohg))?$");

  /**
   * Standardmuster: Datum, worum es geht, von wem. Monatliche Schreiben beginnen mit dem Monat
   * ("2026-11 Lohnabrechnung Musterfirma"). Rechtsformen und Doppelungen fallen weg.
   */
  private static String standard(LocalDate d, String sender, String subject) {
    String day = d.toString();
    String what = subject == null ? "" : subject.trim();
    Matcher m = MONTHLY.matcher(what);
    if (m.matches()) {
      int month = Classifier.monthOf(m.group(2));
      day = m.group(3) + "-" + (month < 10 ? "0" : "") + month;
      what = m.group(1).trim();
    }
    String who = sender == null ? "" : sender.trim();
    String plain = LEGAL_FORM.matcher(who).replaceFirst("").trim();
    if (plain.length() >= 2) who = plain;
    if (NO_SENDER.matcher(what).matches()) who = "";
    if (!who.isEmpty() && (" " + what.toLowerCase(Locale.GERMAN) + " ").contains(" " + who.toLowerCase(Locale.GERMAN) + " ")) who = "";
    String full = (day + " " + what + " " + who).trim().replaceAll(" +", " ");
    // zu lang: am Wortende kuerzen, nicht mitten im Wort
    if (full.length() > 80) full = full.substring(0, Math.max(40, full.lastIndexOf(' ', 80)));
    String name = ArchiveConfig.clean(full);
    return (name.isEmpty() ? day : name) + ".pdf";
  }

  /** Beispiel fuer die Vorschau im Editor. */
  public static String example(String scheme) {
    return render(scheme, LocalDate.of(2026, 11, 20), "Rechnung", "Stadtwerke", "Strom");
  }

  private static String replace(String text, String key, String value) {
    String v = value == null ? "" : value.trim();
    // Gross-/Kleinschreibung der Platzhalter egal
    int i;
    String lower = text.toLowerCase(Locale.ROOT);
    StringBuilder sb = new StringBuilder();
    int from = 0;
    while ((i = lower.indexOf(key, from)) >= 0) {
      sb.append(text, from, i).append(v);
      from = i + key.length();
    }
    sb.append(text.substring(from));
    return sb.toString();
  }
}
