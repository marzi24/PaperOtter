package de.papernest.drive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Gelesene Zeilen, die zu einem Feld passen: zum Antippen statt Abtippen. */
public final class LinePicks {

  private static final int MAX = 5;
  private static final Pattern MONEY = Pattern.compile("(?<![\\d.,])(\\d{1,3}(?:[. ]\\d{3})+,\\d{2}|\\d+,\\d{2})(?!\\d|\\s?%)");
  private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\d])[\\p{L}\\d][\\p{L}\\d./-]{3,28}[\\p{L}\\d](?![\\p{L}\\d])");

  private LinePicks() {}

  /** Moegliche Absender: zuerst Firmennamen, dann kurze Zeilen vom Anfang des Schreibens. */
  public static List<String> sender(String text) {
    List<String> lines = lines(text);
    List<String> out = new ArrayList<>();
    for (String l : lines) {
      if (Classifier.NOT_SENDER_LINE.matcher(l).matches()) continue;
      for (String c : Classifier.companies(l)) add(out, c, 3);
    }
    // Amt, Praxis, Verein …
    for (int i = 0; i < Math.min(25, lines.size()); i++) {
      String l = lines.get(i);
      if (l.length() > 60 || !name(l) || Classifier.ADDRESSY.matcher(l).matches()) continue;
      Matcher city = Classifier.CITY_ORG.matcher(l);
      if (city.matches()) add(out, city.group(1), 4);
      else if (Classifier.ORG.matcher(l).matches()) add(out, Classifier.tidySender(l), 4);
    }
    for (int i = 0; i < Math.min(15, lines.size()); i++) {
      String l = lines.get(i);
      if (!name(l) || l.length() > 45 || Classifier.headline(l)) continue;
      if (Classifier.RECIPIENT.matcher(l).matches() || Classifier.ADDRESSY.matcher(l).matches()) continue;
      if (i > 0 && Classifier.RECIPIENT.matcher(lines.get(i - 1)).matches()) continue;
      add(out, Classifier.tidySender(l), MAX);
    }
    return out;
  }

  /** Moegliche Betreffs: kurze Zeilen ohne Anschrift, aus der ersten Haelfte des Schreibens. */
  public static List<String> subject(String text) {
    List<String> lines = lines(text);
    List<String> out = new ArrayList<>();
    for (String l : lines) {
      if (Classifier.SUBJECT_LABEL.matcher(l).find()) add(out, l.replaceFirst("^[^:.]*[:.]\\s*", ""), MAX);
    }
    // Ueberschriften nennen die Dokumentart
    for (String l : lines) {
      if (usable(l) && Classifier.headline(l)) add(out, Classifier.titleOf(l), MAX);
    }
    for (int i = 0; i < Math.min(40, lines.size()); i++) {
      String l = lines.get(i);
      if (usable(l) && Classifier.companies(l).isEmpty()) add(out, Classifier.titleOf(l), MAX);
    }
    return out;
  }

  /** Betraege im Text, groesster zuerst. */
  public static List<String> amount(String text) {
    List<String> found = new ArrayList<>();
    Matcher m = MONEY.matcher(ReadFix.text(text));
    while (m.find()) {
      String a = Classifier.normalizeAmount(m.group(1));
      if (!a.isEmpty() && !found.contains(a) && Classifier.parseAmount(m.group(1)) > 0) found.add(a);
    }
    Collections.sort(found, (a, b) -> Double.compare(value(b), value(a)));
    return found.size() > MAX ? new ArrayList<>(found.subList(0, MAX)) : found;
  }

  /** Nummern im Text (Vertrag, Kunde, Aktenzeichen), ohne Daten, Betraege und Kontonummern. */
  public static List<String> reference(String text) {
    List<String> out = new ArrayList<>();
    for (String l : lines(text)) {
      if (l.matches("(?iu).*(?:iban|(?<!\\p{L})bic(?!\\p{L})|telefon|tel\\.|fax|www\\.|@).*")) continue;
      Matcher m = NUMBER.matcher(l);
      while (m.find()) {
        String n = m.group();
        if (n.replaceAll("\\D", "").length() < 5) continue;
        if (n.matches("\\d{5}") || Classifier.parseFirstDate(n, null) != null) continue; // Postleitzahl, Datum
        add(out, n, MAX);
      }
    }
    return out;
  }

  private static double value(String amount) {
    return Classifier.parseAmount(amount.replace(" €", ""));
  }

  private static List<String> lines(String text) {
    return Classifier.joinHeadings(Classifier.cleanLines(ReadFix.text(text)));
  }

  private static boolean usable(String l) {
    return wordy(l)
        && l.length() <= 70
        && l.matches("(?u)[\\p{Lu}\\d].*\\p{L}{4}.*")
        && !l.contains("%")
        && (l.indexOf(')') < 0 || l.indexOf('(') >= 0)
        && !Classifier.isSentence(l)
        && !Classifier.ADDRESSY.matcher(l).matches()
        && !Classifier.RECIPIENT.matcher(l).matches()
        && !Classifier.SALUTATION.matcher(l).matches();
  }

  /** Koennte ein Name sein: nur Buchstaben und Satzzeichen, keine Tabellenzeile. */
  private static boolean name(String l) {
    return wordy(l) && !l.matches(".*\\d.*") && !Classifier.isSentence(l);
  }

  /** Mindestens vier Buchstaben, und die Buchstaben ueberwiegen. */
  private static boolean wordy(String l) {
    int letters = 0;
    int other = 0;
    for (char c : l.toCharArray()) {
      if (Character.isLetter(c)) letters++;
      else if (c != ' ') other++;
    }
    return letters >= 4 && letters > other * 2;
  }

  private static void add(List<String> out, String s, int max) {
    String t = s == null ? "" : s.trim();
    if (t.length() < 3 || out.size() >= max) return;
    for (String o : out) if (o.equalsIgnoreCase(t)) return;
    out.add(t);
  }
}
