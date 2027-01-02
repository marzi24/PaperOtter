package de.papernest.drive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Ordner im eigenen Ablage-Profil vorschlagen, wenn es weder Regel noch gelernte Zuordnung gibt:
 * Themenbereich ("Versicherungen") und darin der Unterordner, der zur Dokumentart oder zum Betreff
 * passt ("Haftpflicht &amp; Hausrat"). Die Ordner duerfen beliebig heissen, z. B. "04 Finanzen"
 * statt "04 Banken und Geldanlagen".
 */
public final class FolderGuess {

  /** Vorschlag mit Begruendung fuer die Anzeige. */
  public static final class Guess {
    public final ArchiveConfig.Item folder;
    public final String reason;

    Guess(ArchiveConfig.Item folder, String reason) {
      this.folder = folder;
      this.reason = reason;
    }
  }

  /** Wortstaemme fuer den Themenbereich, Index wie Classifier.CATEGORIES (0: kein Thema). */
  private static final String[][] TOPICS = {
    {},
    {"persoenlich", "privat"},
    {"wohn", "miete", "haus"},
    {"auto", "mobil", "kfz", "fahrzeug"},
    {"finanz", "bank", "geld", "konto"},
    {"versicherung"},
    {"gesund", "medizin", "arzt"},
    {"beruf", "arbeit", "job"},
    {"bildung", "hochschul", "studium", "schule", "uni "},
    {"einkauf", "einkaeuf", "garantie", "kauf"},
    {"behoerde", "steuer", "amt"},
    {"freizeit", "urlaub", "reise", "hobby", "sonstig"},
  };

  /** Woerter, die allein keinen Ordner bestimmen. */
  private static final Set<String> GENERIC =
      new HashSet<>(
          Arrays.asList(
              "stadt", "gemeinde", "bank", "versicherung", "versicherungen", "sonstige", "sonstiges",
              "allgemein", "allgemeines", "dokumente", "unterlagen", "rechnungen", "vertraege",
              "deutsche", "deutschland", "service", "gruppe", "archiv", "eingang"));

  private FolderGuess() {}

  /**
   * @param selectable waehlbare Ordner
   * @param category Themenbereich aus Classifier (Eintrag aus CATEGORIES)
   * @param kind Dokumentart aus dem Standardregelwerk oder null
   * @return Vorschlag oder null
   */
  public static Guess guess(
      ArchiveConfig config,
      List<ArchiveConfig.Item> selectable,
      String category,
      String subject,
      Rulebook.Kind kind) {
    ArchiveConfig.Item exact = ArchiveConfig.byName(selectable, category);
    int topic = Arrays.asList(Classifier.CATEGORIES).indexOf(category);
    ArchiveConfig.Item root = exact != null && topic != 0 ? exact : topicFolder(selectable, topic);
    boolean specific = kind != null && !kind.generic;
    if (root == null && specific && kind.topic == topic) {
      // Kein passender Hauptordner: vielleicht gibt es irgendwo genau einen passenden Ordner
      ArchiveConfig.Item any = bestFor(kind, selectable, null, config);
      if (any != null) return new Guess(any, "erkannt am Inhalt");
    }
    if (root == null) return exact == null ? null : new Guess(exact, "");
    if (specific) {
      ArchiveConfig.Item fit = bestFor(kind, selectable, root, config);
      if (fit != null) return new Guess(fit, "erkannt am Inhalt");
    }
    String subj = FilingRules.fold(subject);
    ArchiveConfig.Item best = root;
    int bestScore = 0;
    for (ArchiveConfig.Item it : selectable) {
      if (it == root || !isBelow(config, it, root)) continue;
      int score = 0;
      for (String w : words(it.name)) if (subj.contains(w)) score += w.length();
      if (score > bestScore) {
        bestScore = score;
        best = it;
      }
    }
    if (best == root && specific) {
      // Kein eigener Unterordner: "Sonstige", wenn es ihn gibt
      for (ArchiveConfig.Item it : selectable) {
        if (it.parent.equals(root.id) && FilingRules.fold(it.name).matches("(?:\\d+ )?sonstige[rs]?")) {
          best = it;
        }
      }
    }
    return new Guess(best, "erkannt am Inhalt");
  }

  /** Ordner mit dem besten Namen fuer die Dokumentart (unter root oder ueberall) oder null. */
  private static ArchiveConfig.Item bestFor(
      Rulebook.Kind kind, List<ArchiveConfig.Item> selectable, ArchiveConfig.Item root, ArchiveConfig config) {
    ArchiveConfig.Item best = null;
    int bestScore = 0;
    for (ArchiveConfig.Item it : selectable) {
      if (it == root || root != null && !isBelow(config, it, root)) continue;
      int score = Rulebook.folderFit(kind, it.name);
      if (score == 0) continue;
      score -= config.chain(it).size() * 2; // weiter oben ist allgemeiner
      if (score > bestScore) {
        bestScore = score;
        best = it;
      }
    }
    return best;
  }

  /** Bester Unterordner von {@code root} fuer die Dokumentart oder null. */
  static ArchiveConfig.Item below(
      Rulebook.Kind kind, List<ArchiveConfig.Item> selectable, ArchiveConfig.Item root, ArchiveConfig config) {
    return bestFor(kind, selectable, root, config);
  }

  /** Genau ein Ordner, der heisst wie der Absender oder wie dessen erstes Wort. */
  static ArchiveConfig.Item senderFolder(
      ArchiveConfig config, List<ArchiveConfig.Item> selectable, String sender) {
    String s = SenderRules.normalize(sender);
    if (s.length() < 3) return null;
    ArchiveConfig.Item part = null;
    int parts = 0;
    ArchiveConfig.Item full = null;
    int fulls = 0;
    for (ArchiveConfig.Item it : selectable) {
      String n = SenderRules.normalize(it.name).replaceFirst("^\\d+ ", "");
      if (n.length() < 3 || GENERIC.contains(n)) continue;
      if (n.equals(s)) {
        full = it;
        fulls++;
      } else if (n.length() >= 5 && s.startsWith(n + " ")) {
        part = it;
        parts++;
      }
    }
    if (fulls == 1) return full;
    return fulls == 0 && parts == 1 ? part : null;
  }

  /** Oberster Ordner, dessen Name zum Themenbereich passt. */
  private static ArchiveConfig.Item topicFolder(List<ArchiveConfig.Item> selectable, int topic) {
    if (topic < 0 || TOPICS[topic].length == 0) return null;
    for (String stem : TOPICS[topic]) {
      for (ArchiveConfig.Item it : selectable) {
        if (!it.parent.isEmpty()) continue;
        String n = " " + FilingRules.fold(it.name).replaceAll("[^a-z0-9]+", " ") + " ";
        if (stem.length() >= 5 ? n.contains(stem) : n.contains(" " + stem)) return it;
      }
    }
    return null;
  }

  private static boolean isBelow(
      ArchiveConfig config, ArchiveConfig.Item it, ArchiveConfig.Item root) {
    for (ArchiveConfig.Item c : config.chain(it)) if (c.id.equals(root.id)) return true;
    return false;
  }

  private static List<String> words(String name) {
    List<String> out = new ArrayList<>();
    for (String w : FilingRules.fold(name).split("[^a-z0-9]+")) {
      // "Nebenkosten", "Haftpflicht"; Mehrzahl-n/-en am Ende stoert beim Vergleich nicht
      if (w.length() < 3 || w.matches("\\d+") || GENERIC.contains(w)) continue;
      if (w.length() > 8 && w.endsWith("en")) w = w.substring(0, w.length() - 2);
      if (w.length() >= 5 || w.equals("kfz")) out.add(w);
    }
    return out;
  }
}
