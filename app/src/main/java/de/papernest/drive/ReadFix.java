package de.papernest.drive;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Typische Lesefehler der Texterkennung ausgleichen, bevor der Text ausgewertet wird. Der
 * gespeicherte Text bleibt unveraendert. Ein verirrtes Zeichen vor der Ueberschrift ("i
 * Zulassungsbescheinigung") oder gesperrte Schrift ("E i n k o m m e n") darf nicht das ganze
 * Ergebnis kippen.
 */
public final class ReadFix {

  private ReadFix() {}

  /** Einzelne Zeichen vor einem grossgeschriebenen Wort: "i Zulassung…", "— Versicherung…". */
  private static final Pattern LEAD =
      Pattern.compile("^(?:[|~—–®©=;:.,'\"_<>&\\\\-]+\\s+|\\p{Ll}\\s+)+(?=\\p{Lu}[\\p{L}-]{2})");
  /** Zeichensalat am Ende: "… ig =", "… _". */
  private static final Pattern TAIL = Pattern.compile("(?:\\s+\\p{Ll}{1,2})?(?:\\s+[=|~_^<>\\\\{}©®]+)+$");

  private static final String[][] WORDS = {
    {"(?<!\\p{L})f(?:ii|i|li|ti|u)r(?!\\p{L})", "für"},
    {"(?<!\\p{L})F(?:ii|i|li|ti|u)r(?!\\p{L})", "Für"},
    {"(?<!\\p{L})(?:ii|u)ber(?!\\p{L})", "über"},
    {"(?<!\\p{L})B(?:ii|li|u)rger", "Bürger"},
    {"(?<!\\p{L})[UÜ]berweisung", "Überweisung"},
    {"(?<!\\p{L})[GQ]uittung", "Quittung"},
    {"(?<!\\p{L})Dr,(?=\\s)", "Dr."},
    {"(?i)(?<!\\p{L})Teil (?:ii|il|li|ll|l1|1l|11)(?![\\p{L}\\d])", "Teil II"},
  };
  private static final Pattern[] WORD_PATTERNS = new Pattern[WORDS.length];

  static {
    for (int i = 0; i < WORDS.length; i++) WORD_PATTERNS[i] = Pattern.compile(WORDS[i][0]);
  }

  /** Amtliche Papiere, deren erster Buchstabe gern im Locherloch verschwindet. */
  private static final String[] PAPERS = {
    "Fischereischein", "Personalausweis", "Reisepass", "Führerschein", "Führungszeugnis", "Geburtsurkunde",
    "Heiratsurkunde", "Eheurkunde", "Sterbeurkunde", "Meldebescheinigung", "Bewohnerparkausweis", "Parkausweis",
    "Jagdschein", "Waffenbesitzkarte", "Gewerbeanmeldung", "Kinderreisepass", "Aufenthaltstitel"
  };

  /** Ganzen Text bereinigen, Zeile fuer Zeile. */
  public static String text(String s) {
    if (s == null || s.isEmpty()) return "";
    StringBuilder sb = new StringBuilder(s.length());
    for (String l : s.split("\\r?\\n", -1)) {
      if (sb.length() > 0) sb.append('\n');
      sb.append(line(l));
    }
    return sb.toString();
  }

  static String line(String l) {
    String t = l.trim();
    if (t.length() < 3) return t;
    t = spaced(t);
    t = LEAD.matcher(t).replaceFirst("");
    t = TAIL.matcher(t).replaceFirst("");
    for (int i = 0; i < WORDS.length; i++) t = WORD_PATTERNS[i].matcher(t).replaceAll(WORDS[i][1]);
    return firstLetter(t);
  }

  /** "ischereischein Lebenszeit" -> "Fischereischein Lebenszeit". */
  private static String firstLetter(String t) {
    int end = t.indexOf(' ');
    String w = end < 0 ? t : t.substring(0, end);
    if (w.length() < 7 || !Character.isLowerCase(w.charAt(0))) return t;
    for (String p : PAPERS) {
      if (p.length() - w.length() <= 2 && p.length() > w.length() && p.endsWith(w)) return p + t.substring(w.length());
    }
    return t;
  }

  /**
   * Gesperrte Schrift zusammenziehen: eine Folge kurzer Wortstuecke mit mindestens drei einzelnen
   * Kleinbuchstaben ("Ei n komme ns t e u e r"). Echte Saetze haben keine drei davon.
   */
  static String spaced(String t) {
    String[] w = t.split(" +");
    List<String> out = new ArrayList<>();
    int i = 0;
    while (i < w.length) {
      int j = i;
      int single = 0;
      boolean end = false;
      // erstes Stueck darf gross anfangen, danach nur Kleinbuchstaben; Satzzeichen beendet das Wort
      while (j < w.length && !end) {
        Matcher m = PIECE.matcher(w[j]);
        if (!m.matches() || j > i && Character.isUpperCase(w[j].codePointAt(0))) break;
        if (j == i && !Character.isUpperCase(w[j].codePointAt(0))) break;
        if (m.group(1).length() == 1 && j > i) single++;
        end = !m.group(2).isEmpty();
        j++;
      }
      if (j - i >= 5 && single >= 3) {
        StringBuilder sb = new StringBuilder();
        for (int k = i; k < j; k++) sb.append(w[k]);
        out.add(sb.toString());
        i = j;
      } else {
        out.add(w[i++]);
      }
    }
    return String.join(" ", out);
  }

  private static final Pattern PIECE = Pattern.compile("(\\p{L}{1,5})([,;:.]?)");
}
