package de.papernest.drive;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Standardregelwerk: erkennt die Dokumentart ("Stromabrechnung", "Kfz-Versicherung", "Arztrechnung"
 * …) und bekannte Absender. Die Dokumentart bestimmt Typ, Themenbereich, passende Ordner und bei
 * wiederkehrenden Schreiben den Betreff. Was der Nutzer beim Pruefen aendert, merkt sich {@link
 * SenderRules} je Absender und Dokumentart und geht vor.
 */
public final class Rulebook {

  /** Eine Dokumentart. */
  public static final class Kind {
    public final String name;
    public final String type;
    /** Index in Classifier.CATEGORIES oder -1. */
    public final int topic;
    /** Ordner haengt am Absender, nicht an der Art (Angebot, Mahnung …). */
    public final boolean generic;
    public final boolean yearly;
    public final boolean monthly;
    /** Wortstaemme fuer den Ordnernamen (ohne Umlaute), die wichtigsten zuerst. */
    public final List<String> folders;
    private final List<Title> titles = new ArrayList<>();
    private final List<String> words = new ArrayList<>();

    Kind(String[] f) {
      name = f[0];
      type = f[1];
      topic = "-".equals(f[2]) ? -1 : TOPIC_CODES.indexOf(f[2]) + 1;
      generic = f[3].contains("*");
      yearly = f[3].contains("J");
      monthly = f[3].contains("M");
      folders = split(f[4]);
      for (String t : split(f[5])) titles.add(new Title(t));
      words.addAll(split(f[6]));
    }

    public boolean periodic() {
      return yearly || monthly;
    }

    @Override
    public String toString() {
      return name;
    }
  }

  /** Titelmuster; wird erst uebersetzt, wenn sein laengstes Wort ueberhaupt im Text vorkommt. */
  private static final class Title {
    private final String source;
    private final String longest;
    private Pattern pattern;

    Title(String source) {
      this.source = source;
      String best = "";
      for (String w : source.toLowerCase(Locale.GERMAN).split("[*\\s]+")) {
        if (w.length() > best.length()) best = w;
      }
      longest = best;
    }

    /** null, wenn es in diesem Text nicht passen kann. */
    synchronized Pattern in(String lowerText) {
      if (!lowerText.contains(longest)) return null;
      if (pattern == null) pattern = titlePattern(source);
      return pattern;
    }
  }

  /** Bekannter Absender. */
  static final class Known {
    final int topic;
    final String name;
    final List<String> keys = new ArrayList<>();
    final List<String> domains;

    Known(String[] f) {
      topic = TOPIC_CODES.indexOf(f[0]) + 1;
      name = f[1];
      keys.add(SenderRules.normalize(name));
      for (String a : split(f[2])) keys.add(SenderRules.normalize(a));
      keys.removeIf(k -> k.isEmpty());
      domains = split(f[3]);
    }
  }

  /** Ergebnis der Erkennung. */
  public static final class Match {
    public final Kind kind;
    final int score;
    /** Der Titel des Dokuments nennt die Art. */
    public final boolean sure;
    /** Zeile, an der die Art erkannt wurde, oder "". */
    final String line;

    Match(Kind kind, int score, boolean sure, String line) {
      this.kind = kind;
      this.score = score;
      this.sure = sure;
      this.line = line;
    }
  }

  /** Reihenfolge wie Classifier.CATEGORIES ab Index 1; R (Freizeit/Reise) = 11 Sonstiges. */
  private static final String TOPIC_CODES = "PWAFVGBSEOR";

  private static final List<Kind> KINDS = new ArrayList<>();
  private static final List<Known> SENDERS = new ArrayList<>();

  static {
    for (String l : RulebookData.KINDS.split("\n")) {
      if (!l.trim().isEmpty()) KINDS.add(new Kind(l.trim().split("\\|", -1)));
    }
    for (String l : RulebookData.SENDERS.split("\n")) {
      if (!l.trim().isEmpty()) SENDERS.add(new Known(l.trim().split("\\|", -1)));
    }
  }

  private Rulebook() {}

  public static List<Kind> kinds() {
    return Collections.unmodifiableList(KINDS);
  }

  static List<Known> senders() {
    return Collections.unmodifiableList(SENDERS);
  }

  public static Kind byName(String name) {
    if (name == null || name.isEmpty()) return null;
    for (Kind k : KINDS) if (k.name.equalsIgnoreCase(name.trim())) return k;
    return null;
  }

  private static List<String> split(String s) {
    List<String> out = new ArrayList<>();
    for (String p : s.split(",")) if (!p.trim().isEmpty()) out.add(p.trim());
    return out;
  }

  /** "*rechnung" = beliebiger Wortteil davor, "zusatzbeitrag*" = beliebig weiter. */
  static Pattern titlePattern(String t) {
    boolean open = t.startsWith("*");
    boolean more = t.endsWith("*");
    String core = t.substring(open ? 1 : 0, t.length() - (more ? 1 : 0)).trim();
    StringBuilder sb = new StringBuilder("(?iu)(?<!\\p{L}|\\p{L}-)");
    if (open) sb.append("[\\p{L}-]*");
    boolean firstPart = true;
    for (String part : core.split("\\*")) {
      if (!firstPart) sb.append(".{0,40}?");
      firstPart = false;
      boolean firstWord = true;
      for (String w : part.trim().split("\\s+")) {
        if (!firstWord) sb.append("\\s+");
        firstWord = false;
        sb.append(Pattern.quote(w));
      }
    }
    if (!more) sb.append("(?!\\p{L}|-\\p{L}|s?-?(?:nr|nummer)|\\s?-?\\s?nr\\.?:)");
    return Pattern.compile(sb.toString());
  }

  // ------------------------------------------------------------------ Dokumentart

  /**
   * Dokumentart mit den meisten Punkten oder null.
   *
   * @param subject Betreffzeile (zaehlt wie eine Ueberschrift) oder ""
   * @param topic Themenbereich des bekannten Absenders oder -1
   * @param off ausgeschaltete Arten (Namen) oder null
   */
  static Match detect(List<String> lines, String subject, int topic, Set<String> off) {
    String text = ("\n" + String.join("\n", lines) + "\n").toLowerCase(Locale.GERMAN);
    List<String> heads = new ArrayList<>();
    List<Integer> places = new ArrayList<>();
    if (!subject.isEmpty()) {
      heads.add(subject);
      places.add(0);
    }
    for (int i = 0; i < Math.min(lines.size(), 70); i++) {
      String l = lines.get(i);
      if (l.length() > 110 || l.length() < 3 || Classifier.isSentence(l)) continue;
      heads.add(l);
      places.add(i);
    }
    String headText = String.join("\n", heads).toLowerCase(Locale.GERMAN);
    Match best = null;
    int bestRank = 0;
    for (Kind k : KINDS) {
      if (off != null && off.contains(k.name)) continue;
      int title = 0;
      int titleLen = 0;
      boolean start = false;
      String line = "";
      for (Title t : k.titles) {
        Pattern p = t.in(headText);
        if (p == null) continue;
        for (int h = 0; h < heads.size(); h++) {
          String l = heads.get(h);
          Matcher m = p.matcher(l);
          if (!m.find()) continue;
          // Titel stehen am Zeilenanfang; davor hoechstens "Ihre", "Unser Zeichen" o. ae.
          boolean atStart = PREFIX.matcher(l.substring(0, m.start())).matches();
          if (k.generic && !atStart) continue;
          int v = places.get(h) < 45 ? (atStart ? 8 : 5) : (atStart ? 3 : 1);
          if (v > title || v == title && m.end() - m.start() > titleLen) {
            title = v;
            titleLen = m.end() - m.start();
            line = l;
            start = atStart && v == 8;
          }
        }
      }
      int hits = 0;
      int bonus = 0;
      for (String w : k.words) {
        char c = w.charAt(0);
        String word = c == '+' || c == '-' ? w.substring(1) : w;
        if (!contains(text, word)) continue;
        if (c == '-') bonus -= 4;
        else if (c == '+') bonus += 4;
        else hits++;
      }
      int score = title + Math.min(hits, 4) * 2 + bonus;
      if (topic > 0 && k.topic == topic) score += 2;
      if (k.generic) score -= 1;
      // Ohne Titel braucht es mindestens vier verschiedene Merkmale oder ein starkes und zwei
      // weitere; in langen Texten kommt vieles zufaellig vor
      if (title == 0 && hits < 5 && bonus <= 0 && text.length() > 6000) continue;
      if (title == 0 ? score < 8 : score < 6) continue;
      // Gleichstand: der laengere Titel ist der genauere ("Lohnsteuerbescheinigung")
      int rank = score * 100 + Math.min(titleLen, 60);
      if (rank > bestRank) {
        bestRank = rank;
        best = new Match(k, score, start && score >= 8, line);
      }
    }
    return best;
  }

  private static final Pattern PREFIX =
      Pattern.compile(
          "(?iu)[^\\p{L}]*(?:(?:ihre?|unsere?|neue[rs]?|original|kopie|duplikat|betreff|betr\\.?|betrifft|re|aktuelle[rs]?"
              + "|elektronische[rs]?|digitale[rs]?|jährliche[rs]?|vorläufige[rs]?|befristete[rs]?)\\s*:?\\s+){0,2}[^\\p{L}]*");

  /** Als eigenes Wort (am Anfang), damit "wagen" nicht in "Volkswagen" gefunden wird. */
  private static boolean contains(String text, String word) {
    String w = word.toLowerCase(Locale.GERMAN);
    int from = 0;
    while (true) {
      int i = text.indexOf(w, from);
      if (i < 0) return false;
      boolean startOk = i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1));
      int end = i + w.length();
      // kurze Woerter muessen ganz passen (ice, visa, fin), lange duerfen weitergehen
      boolean endOk = w.length() > 5 || end >= text.length() || !Character.isLetterOrDigit(text.charAt(end));
      if (startOk && endOk) return true;
      from = i + 1;
    }
  }

  // ------------------------------------------------------------------ Absender

  /** Bekannter Absender zu einem erkannten Namen ("HUK24 AG" -> HUK24) oder null. */
  static Known known(String sender) {
    String s = SenderRules.normalize(sender);
    if (s.isEmpty()) return null;
    Known best = null;
    int bestLen = 0;
    for (Known k : SENDERS) {
      for (String key : k.keys) {
        if ((s.equals(key) || s.startsWith(key + " ")) && key.length() > bestLen) {
          best = k;
          bestLen = key.length();
        }
      }
    }
    return best;
  }

  /** Bekannter Absender, wenn die Zeile aus nichts anderem besteht (Logo), sonst null. */
  static Known exactly(String line) {
    String s = SenderRules.normalize(line);
    if (s.length() < 3) return null;
    // Kuerzel (ING, WGV) nur in Grossbuchstaben: "ing" ist oft der Rest eines Logos
    if (s.length() < 5 && !line.trim().equals(line.trim().toUpperCase(Locale.GERMAN))) return null;
    for (Known k : SENDERS) if (!k.domains.isEmpty() && k.keys.contains(s)) return k;
    return null;
  }

  /** Kurzname fuer einen erkannten Absender, sonst unveraendert. Orte bleiben ("Sparkasse Musterstadt"). */
  public static String shortName(String sender) {
    Known k = known(sender);
    if (k == null) return sender == null ? "" : sender.trim();
    // Behoerden und Sparkassen gibt es oft: da ist der Ort wichtig
    if (k.domains.isEmpty() && !Character.isUpperCase(k.name.charAt(k.name.length() - 1))) {
      if (sender.trim().length() > k.name.length() + 2) return sender.trim();
    }
    return k.name;
  }

  /** Bekannter Absender ueber seine Internet-Adresse im Text oder null. */
  static Known byDomain(String text) {
    for (String mark : SenderNames.marksIn(text)) {
      for (Known k : SENDERS) if (k.domains.contains(mark)) return k;
    }
    return null;
  }

  /**
   * Bekannte Marke mitten im Text ("Sie sind bereits comdirect Kunde?"), wenn es sonst keinen
   * Hinweis gibt. Nur eindeutige Namen, und nicht in Zeilen zu Zahlung und Konto.
   */
  static Known mentioned(List<String> lines) {
    Known best = null;
    int bestCount = 0;
    boolean tie = false;
    for (Known k : SENDERS) {
      if (k.domains.isEmpty() || k.name.length() < 6 || k.name.indexOf(' ') >= 0) continue;
      Pattern p = Pattern.compile("(?<![\\p{L}\\d.@-])" + Pattern.quote(k.name) + "(?![\\p{L}\\d]|\\.\\p{L})");
      int n = 0;
      for (String l : lines) {
        if (PAYMENT.matcher(l).find()) continue;
        if (p.matcher(l).find()) n++;
      }
      if (n > bestCount) {
        best = k;
        bestCount = n;
        tie = false;
      } else if (n > 0 && n == bestCount) {
        tie = true;
      }
    }
    return tie ? null : best;
  }

  private static final Pattern PAYMENT =
      Pattern.compile("(?iu)iban|bic|bankverbindung|überweis|karte|debit|zahlung|konto:|kontoinhaber|lastschrift");

  // ------------------------------------------------------------------ Zeitraum und Betreff

  private static final String DAY = "(\\d{1,2}\\.\\s?\\d{1,2}\\.\\s?(?:\\d{4}|\\d{2}))";
  private static final Pattern PERIOD =
      Pattern.compile("(?iu)" + DAY + "\\s*(?:-|–|—|bis(?: zum)?)\\s*" + DAY);
  private static final Pattern YEAR = Pattern.compile("(?<![\\d.,/-])((?:19|20)\\d{2})(?![\\d,/-]|\\.\\d)");
  private static final Pattern YEAR_OF =
      Pattern.compile(
          "(?iu)(?:bescheid|abrechnung|rechnung|bescheinigung|jahr|steuerjahr|kalenderjahr|veranlagungszeitraum)\\s+(?:für\\s+(?:das\\s+(?:kalender)?jahr\\s+)?)?((?:19|20)\\d{2})(?![\\d./-])");
  private static final String[] MONTHS = {
    "Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober",
    "November", "Dezember"
  };

  /**
   * Zeitraum, um den es geht (letzter Tag): aus dem Titel ("Stromabrechnung 2025"), dem
   * Abrechnungszeitraum oder dem Dokumentdatum.
   */
  static LocalDate period(Kind kind, String title, List<String> lines, LocalDate date) {
    LocalDate month = Classifier.monthIn(title);
    if (month != null) return month;
    Matcher y = YEAR.matcher(title);
    if (kind.yearly && y.find()) return LocalDate.of(Integer.parseInt(y.group(1)), 12, 31);
    if (kind.yearly) {
      // "Bescheid für 2025": das Jahr, um das es geht, nicht das des Schreibens
      for (int i = 0; i < Math.min(lines.size(), 60); i++) {
        Matcher m = YEAR_OF.matcher(lines.get(i));
        if (m.find()) return LocalDate.of(Integer.parseInt(m.group(1)), 12, 31);
      }
    }
    for (int i = 0; i < Math.min(lines.size(), 120); i++) {
      Matcher m = PERIOD.matcher(lines.get(i));
      if (!m.find()) continue;
      LocalDate a = Classifier.parseFirstDate(m.group(1).replace(" ", ""), null);
      LocalDate b = Classifier.parseFirstDate(m.group(2).replace(" ", ""), null);
      if (a == null || b == null || !b.isAfter(a)) continue;
      long days = java.time.temporal.ChronoUnit.DAYS.between(a, b);
      if (kind.yearly && days >= 180 && days <= 400) return b.getDayOfYear() < 15 ? b.minusDays(15) : b;
      if (kind.monthly && days >= 25 && days <= 35) return b.getDayOfMonth() < 5 ? b.minusDays(5) : b;
    }
    return date;
  }

  /** Betreff fuer wiederkehrende Schreiben: "Stromabrechnung 2025", "Lohnabrechnung November 2026". */
  static String subject(Kind kind, LocalDate period) {
    if (period == null) return kind.name;
    if (kind.monthly) return kind.name + " " + MONTHS[period.getMonthValue() - 1] + " " + period.getYear();
    return kind.yearly ? kind.name + " " + period.getYear() : kind.name;
  }

  /**
   * Muster aus einem eingetippten Betreff: "Strom 2025" -> "Strom {jahr}". Leer, wenn er nur fuer
   * dieses eine Dokument passt (Nummern).
   */
  public static String template(String subject, LocalDate period, LocalDate date) {
    String t = subject == null ? "" : subject.trim();
    if (t.isEmpty()) return "";
    for (LocalDate d : new LocalDate[] {period, date}) {
      if (d == null) continue;
      t = t.replaceAll("(?<!\\d)" + d.getYear() + "(?!\\d)", "{jahr}");
      t = t.replaceAll("(?iu)(?<!\\p{L})" + MONTHS[d.getMonthValue() - 1] + "(?!\\p{L})", "{monat}");
    }
    return t.matches(".*\\d.*") ? "" : t;
  }

  /** Muster fuer ein neues Dokument ausfuellen. */
  public static String fill(String template, LocalDate period) {
    if (template == null || template.isEmpty()) return "";
    if (period == null) return template.contains("{") ? "" : template;
    return template
        .replace("{jahr}", String.valueOf(period.getYear()))
        .replace("{monat}", MONTHS[period.getMonthValue() - 1]);
  }

  // ------------------------------------------------------------------ Ordner

  /** Punkte, wie gut ein Ordnername zur Dokumentart passt (0 = gar nicht). */
  static int folderFit(Kind kind, String folderName) {
    String n = " " + FilingRules.fold(folderName).replaceAll("[^a-z0-9]+", " ").trim() + " ";
    int size = kind.folders.size();
    for (int i = 0; i < size; i++) {
      String stem = kind.folders.get(i);
      boolean hit = stem.length() >= 5 ? n.contains(stem) : n.contains(" " + stem);
      if (hit) return 100 - i * 10 + Math.min(stem.length(), 9);
    }
    return 0;
  }

  /**
   * Gehoert der Ordner erkennbar zu einer anderen Dokumentart? "Haftpflicht &amp; Hausrat" ist fuer
   * eine Rechtsschutzversicherung falsch, auch wenn der Absender dort schon Dokumente hat.
   */
  static boolean folderIsForOther(Kind kind, String folderName) {
    if (kind.generic || folderFit(kind, folderName) > 0) return false;
    for (Kind k : KINDS) {
      if (k == kind || k.generic || k.topic != kind.topic || k.folders.isEmpty()) continue;
      // nur das wichtigste Wort der anderen Art, sonst passt fast jeder Name zu irgendetwas
      String n = " " + FilingRules.fold(folderName).replaceAll("[^a-z0-9]+", " ").trim() + " ";
      if (n.contains(" " + k.folders.get(0))) return true;
    }
    return false;
  }
}
