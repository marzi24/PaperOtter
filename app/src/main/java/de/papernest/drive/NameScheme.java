package de.papernest.drive;

import java.time.LocalDate;
import java.util.Locale;

/**
 * Dateinamen nach einem Schema mit Platzhaltern, z. B. {@code "{datum} {typ} {absender} {betreff}"}
 * ergibt "2025-03-14 Kaufvertrag Fahrrad.pdf".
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
