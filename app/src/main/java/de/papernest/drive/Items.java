package de.papernest.drive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wofuer wurde bezahlt? Liest die Posten von Kassenbon, Quittung oder Rechnung und macht daraus ein
 * kurzes Wort fuer den Dateinamen: ein oder zwei Artikel werden genannt ("Sakko Hose"), mehrere aus
 * einem Bereich bekommen einen Sammelbegriff ("Angelausrüstung"), sonst zaehlt der teuerste.
 */
public final class Items {

  private Items() {}

  /** Ergebnis: Text fuer den Betreff und die einzelnen Posten (teuerster zuerst) zum Antippen. */
  static final class Found {
    String summary = "";
    final List<String> names = new ArrayList<>();
  }

  /** {Sammelbegriff, Wortstaemme}. Reihenfolge = Vorrang bei Gleichstand. */
  private static final String[][] GROUPS = {
    {"Angelausrüstung", "angel", "spinnrolle", "spinnrute", "rutenhalter", "braid", "wobbler", "gummifisch", "blinker", "kescher", "köder", "jigkopf", "fishing", "daiwa", "shimano", "savage gear", "freilaufrolle", "feederrute"},
    {"Kleidung", "hose", "sakko", "hemd", "jacke", "anzug", "bluse", "kleid", "pullover", "t-shirt", "shirt", "mantel", "rock", "krawatte", "gürtel", "socken", "jeans", "weste", "schal", "mütze", "unterwäsche"},
    {"Schuhe", "schuh", "stiefel", "sneaker", "sandale"},
    {"Werkzeug", "akkuschrauber", "bohrer", "bohrmaschine", "schraube", "dübel", "säge", "hammer", "zange", "schleif", "werkzeug", "schraubendreher"},
    {"Elektronik", "fernseher", "monitor", "notebook", "laptop", "tablet", "smartphone", "kopfhörer", "drucker", "router", "ladegerät", "kabel", "festplatte", "ssd", "kamera", "lautsprecher", "soundbar", "netzteil", "toner", "smartwatch"},
    {"Haushaltsgerät", "waschmaschine", "trockner", "spülmaschine", "geschirrspüler", "kühlschrank", "gefrierschrank", "backofen", "herd", "staubsauger", "mikrowelle", "kaffeemaschine", "wasserkocher", "toaster", "mixer"},
    {"Möbel", "schrank", "regal", "tisch", "stuhl", "sofa", "bett", "matratze", "kommode", "lampe", "teppich", "lattenrost"},
    {"Autoteile", "reifen", "felge", "bremsbelag", "bremsscheibe", "wischerblatt", "motoröl", "autobatterie", "zündkerze"},
    {"Garten", "rasenmäher", "blumenerde", "pflanze", "gartenschlauch", "heckenschere", "grillkohle", "dünger", "grill"},
    {"Tanken", "superbenzin", "super e5", "super e10", "diesel", "benzin", "zapfsäule"},
    {"Lebensmittel", "brot", "milch", "butter", "käse", "joghurt", "banane", "apfel", "tomate", "gurke", "wurst", "schinken", "nudel", "kaffee", "wasser", "bier", "salat", "schokolade"},
    {"Zahnreinigung", "zahnreinigung", "prophylaxe"},
    {"Medikamente", "tabletten", "salbe", "nasenspray", "ibuprofen", "paracetamol", "filmtabl"},
  };

  /** Keine Artikel, auch wenn ein Betrag dahintersteht. */
  private static final Pattern NO_ITEM =
      Pattern.compile(
          "(?iu).*(?:summe|gesamt|total|netto|brutto|mwst|steuer|bezahl|zurück|rückgeld|gegeben|visa|master|karte|girocard"
              + "|ec-|bar(?!\\p{L})|rechnung|überweis|zahlung|betrag|pauschale|pfand|versand|rabatt|gutschein|coupon|aktion|[äa]nderung"
              + "|(?<!\\p{L})derung|terminal|genehmigung|trace|beleg|bon(?!\\p{L})|kasse|konto|iban|telefon|tel\\.|fax|stück|stk|honorar|kosten"
              + "|tse|seite|datum|uhr|faktor|nummer|(?<!\\p{L})nr|menge|einheit|punkte|saldo|skonto|porto|trinkgeld).*");

  private static final String PRICE = "(\\d{1,3}(?:\\.\\d{3})+,\\d{2}|\\d+,\\d{1,2})";
  /** "03 He-Hose 139,50", "Daiwa 23 FUEGO Spinnrolle 84,98 EUR A". */
  private static final Pattern PRICED =
      Pattern.compile(
          "(?iu)^(?:[^\\p{L}\\d]+\\s*)?(?:\\d{1,4}[.)]?\\s*x?\\s+)?(\\p{L}[\\p{L}\\d ./+&'-]{2,60}?)\\s+(?:\\p{L}{1}\\s+)?(?:EUR\\s*|€\\s*)?"
              + PRICE
              + "\\s*(?:€|EUR|E)?\\s*\\*?\\s*[A-Z0-9]?$");
  /** Ueberschrift, unter der der bezahlte Posten steht. */
  private static final Pattern HEAD =
      Pattern.compile(
          "(?iu)^(?:quittung|produkt|artikel|bezeichnung|leistung|beschreibung|leistungsbeschreibung|position|gebühr|gebührenbescheid|verwaltungsgebühr)\\b.{0,25}$");

  private static final class Entry {
    final String line;
    final String noun;
    final double price;

    Entry(String line, String noun, double price) {
      this.line = line;
      this.noun = noun;
      this.price = price;
    }
  }

  /** Posten lesen. {@code receipt}: Kassenbon/Quittung, dort zaehlt auch ein Artikel ohne Preis. */
  static Found find(List<String> lines, boolean receipt) {
    Found f = new Found();
    List<Entry> all = new ArrayList<>();
    for (String l : lines) {
      Matcher m = PRICED.matcher(l);
      if (!m.matches() || NO_ITEM.matcher(m.group(1)).matches()) continue;
      String noun = noun(m.group(1));
      if (!noun.isEmpty()) all.add(new Entry(m.group(1), noun, Classifier.parseAmount(fill(m.group(2)))));
    }
    if (all.isEmpty() && receipt) {
      // Betraege stehen in einer eigenen Spalte oder wurden nicht gelesen
      for (int i = 0; i < lines.size() && all.isEmpty(); i++) {
        if (!HEAD.matcher(lines.get(i)).matches()) continue;
        for (int j = i + 1; j <= Math.min(lines.size() - 1, i + 3); j++) {
          String l = lines.get(j);
          if (l.length() < 6 || NO_ITEM.matcher(l).matches() || HEAD.matcher(l).matches() || l.endsWith(":")) continue;
          if (l.matches("(?iu).*\\d{5}.*|.*str(?:aße|\\.).*|herrn?|frau")) continue;
          String noun = noun(l);
          if (noun.isEmpty()) continue;
          all.add(new Entry(l, noun, 0));
          break;
        }
      }
      for (int i = 0; i < lines.size() && all.size() < 4; i++) {
        String l = lines.get(i);
        if (l.length() > 30 || NO_ITEM.matcher(l).matches()) continue;
        String noun = knownNoun(l);
        if (!noun.isEmpty() && all.stream().noneMatch(e -> e.noun.equals(noun))) all.add(new Entry(l, noun, 0));
      }
    }
    if (all.isEmpty()) return f;
    all.sort((a, b) -> Double.compare(b.price, a.price));
    Set<String> nouns = new LinkedHashSet<>();
    for (Entry e : all) nouns.add(e.noun);
    f.names.addAll(nouns);
    while (f.names.size() > 6) f.names.remove(f.names.size() - 1);

    String group = group(all, lines);
    if (nouns.size() == 1) {
      f.summary = all.get(0).noun;
    } else if (nouns.size() == 2 && !knownNoun(all.get(0).line).isEmpty() && knownAll(all)) {
      f.summary = String.join(" ", nouns);
    } else {
      f.summary = group.isEmpty() ? all.get(0).noun : group;
    }
    if (!group.isEmpty() && nouns.size() > 2 && !f.names.contains(group)) f.names.add(group);
    return f;
  }

  private static boolean knownAll(List<Entry> all) {
    for (Entry e : all) if (knownNoun(e.line).isEmpty()) return false;
    return true;
  }

  private static String fill(String price) {
    return price.matches(".*,\\d") ? price + "0" : price;
  }

  /** Sammelbegriff, wenn der groesste Teil (nach Wert) aus einem Bereich kommt, sonst "". */
  private static String group(List<Entry> all, List<String> lines) {
    String best = "";
    double bestValue = 0;
    double total = 0;
    for (Entry e : all) total += Math.max(e.price, 0.01);
    for (String[] g : GROUPS) {
      double v = 0;
      int n = 0;
      for (Entry e : all) {
        if (in(g, e.line)) {
          v += Math.max(e.price, 0.01);
          n++;
        }
      }
      if (n >= 2 && v > bestValue) {
        bestValue = v;
        best = g[0];
      }
    }
    return bestValue * 2 >= total ? best : "";
  }

  private static boolean in(String[] group, String text) {
    String t = text.toLowerCase(Locale.GERMAN);
    for (int i = 1; i < group.length; i++) if (t.contains(group[i])) return true;
    for (String w : t.split("[^\\p{L}]+")) {
      if (w.length() < 5) continue;
      for (int i = 1; i < group.length; i++) {
        if (group[i].length() >= 5 && near(w, group[i])) return true; // "Daima" statt "Daiwa"
      }
    }
    return false;
  }

  /** Woerter, die in Artikelzeilen vorkommen, aber nichts sagen. */
  private static final Set<String> FILLER =
      new java.util.HashSet<>(
          Arrays.asList(
              "herren", "damen", "kinder", "professionelle", "professioneller", "neu", "set", "original", "premium", "classic", "basic",
              "der", "die", "das", "und", "mit", "für", "von", "aus", "ohne", "zum", "zur", "lebenszeit", "jahre", "jahr", "stück", "artikel"));

  /** Kurzer Name fuer eine Artikelzeile: bekanntes Hauptwort, sonst die ersten sinnvollen Woerter. */
  static String noun(String line) {
    String known = knownNoun(line);
    if (!known.isEmpty()) return known;
    List<String> keep = new ArrayList<>();
    for (String w : line.replaceAll("[^\\p{L}\\d+&' -]", " ").trim().split("\\s+")) {
      String c = w.replaceAll("^-+|-+$", "");
      if (c.length() < 3 || c.matches(".*\\d.*") || FILLER.contains(c.toLowerCase(Locale.GERMAN))) {
        if (!keep.isEmpty()) break;
        continue;
      }
      if (!Character.isUpperCase(c.codePointAt(0)) && keep.isEmpty()) continue;
      keep.add(Classifier.nice(c));
      if (keep.size() == 2 || c.length() >= 10) break;
    }
    String s = String.join(" ", keep);
    return s.length() >= 4 ? s : "";
  }

  /** Bekanntes Wort aus {@link #GROUPS} als ganzes Hauptwort der Zeile ("He-Hose" -> "Hose"). */
  private static String knownNoun(String line) {
    for (String w : line.split("[\\s/,.;:|()]+")) {
      // Warengruppe der Modehaeuser davor: "He-Hose"
      boolean dept = w.matches("(?iu)(?:he|da|ki|hr|dob|hak)-\\p{L}{3}.*");
      String c = (dept ? w.substring(w.indexOf('-') + 1) : w).replaceAll("^[^\\p{L}]+|[^\\p{L}]+$", "");
      if (c.length() < 4 || !Character.isUpperCase(c.codePointAt(0))) continue;
      String lc = c.toLowerCase(Locale.GERMAN);
      for (String[] g : GROUPS) {
        for (int i = 1; i < g.length; i++) {
          String k = g[i];
          if (k.indexOf(' ') >= 0 || k.equals("daiwa") || k.equals("shimano") || k.equals("fishing") || k.equals("angel") || k.equals("braid")) continue;
          if (lc.endsWith(k) || lc.startsWith(k) && lc.length() - k.length() <= 2) return capital(c);
          // "He-Hoze" statt "He-Hose": ein Buchstabe darf falsch sein, bei kurzen Woertern nur so
          boolean fuzzy = dept || lc.length() >= 7 && k.length() >= 7;
          if (fuzzy && near(lc, k)) return capital(k);
        }
      }
    }
    return "";
  }

  /** Gleich bis auf einen Lesefehler, bei langen Woertern zwei ("Spimrolle" fuer "Spinnrolle"). */
  private static boolean near(String a, String b) {
    int max = Math.max(a.length(), b.length()) >= 9 ? 2 : 1;
    if (Math.abs(a.length() - b.length()) > max || a.charAt(0) != b.charAt(0)) return false;
    int[] row = new int[b.length() + 1];
    for (int j = 0; j < row.length; j++) row[j] = j;
    for (int i = 1; i <= a.length(); i++) {
      int diag = row[0];
      row[0] = i;
      for (int j = 1; j < row.length; j++) {
        int up = row[j];
        row[j] = Math.min(Math.min(row[j], row[j - 1]) + 1, diag + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
        diag = up;
      }
    }
    return row[b.length()] <= max;
  }

  private static String capital(String s) {
    String n = Classifier.nice(s);
    return n.substring(0, 1).toUpperCase(Locale.GERMAN) + n.substring(1);
  }
}
