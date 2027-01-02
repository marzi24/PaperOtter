package de.papernest.drive;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * Absender-Kurznamen: "Musterfirma Technik GmbH", "MUSTERFIRMA TECHNIK" usw. werden zu "Musterfirma".
 *
 * <p>Gespeichert in der Archiv.json unter {@code senders}: {@code {"id": …, "name": "Musterfirma",
 * "aliases": ["Musterfirma Technik GmbH"]}}. Verglichen wird ueber {@link SenderRules#normalize}
 * (ohne Rechtsform, Umlaute ausgeschrieben); ein Absender passt auch, wenn er mit einer
 * Schreibweise beginnt (ab 5 Zeichen), z. B. "Stadtwerke Musterstadt Netze".
 */
public final class SenderNames {

  private SenderNames() {}

  public static List<String> aliases(ArchiveConfig.Item it) {
    List<String> out = new ArrayList<>();
    JSONArray arr = it.raw.optJSONArray("aliases");
    if (arr != null) {
      for (int i = 0; i < arr.length(); i++) {
        String a = arr.optString(i, "").trim();
        if (!a.isEmpty() && !out.contains(a)) out.add(a);
      }
    }
    return out;
  }

  public static void setAliases(ArchiveConfig.Item it, List<String> aliases) {
    JSONArray arr = new JSONArray();
    List<String> seen = new ArrayList<>();
    for (String a : aliases) {
      String t = a == null ? "" : a.trim();
      String key = SenderRules.normalize(t);
      if (t.isEmpty() || key.isEmpty() || seen.contains(key)) continue;
      if (key.equals(SenderRules.normalize(it.name))) continue; // gleich dem Kurznamen
      seen.add(key);
      arr.put(t);
    }
    try {
      it.raw.put("aliases", arr);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Passender Absender-Eintrag oder null. */
  public static ArchiveConfig.Item find(ArchiveConfig c, String sender) {
    String key = SenderRules.normalize(sender);
    if (key.isEmpty()) return null;
    ArchiveConfig.Item best = null;
    int bestLen = 0;
    for (ArchiveConfig.Item it : c.senders) {
      List<String> keys = new ArrayList<>();
      keys.add(SenderRules.normalize(it.name));
      for (String a : aliases(it)) keys.add(SenderRules.normalize(a));
      for (String k : keys) {
        if (k.isEmpty()) continue;
        if (k.equals(key)) return it;
        if (Math.min(k.length(), key.length()) >= 5
            && (key.startsWith(k + " ") || k.startsWith(key + " "))
            && k.length() > bestLen) {
          best = it;
          bestLen = k.length();
        }
      }
    }
    return best;
  }

  /** Kurzname fuer einen erkannten Absender, sonst der Absender selbst. */
  public static String shortName(ArchiveConfig c, String sender) {
    ArchiveConfig.Item it = find(c, sender);
    return it != null ? it.name : sender == null ? "" : sender.trim();
  }

  /**
   * Schreibweise merken: {@code detected} gehoert zu {@code shortName}. Gibt es den Kurznamen noch
   * nicht, wird er angelegt. Gibt true zurueck, wenn sich etwas geaendert hat.
   */
  public static boolean learn(ArchiveConfig c, String shortName, String detected) {
    String s = ArchiveConfig.clean(shortName);
    String d = detected == null ? "" : detected.trim();
    if (s.isEmpty() || d.isEmpty()) return false;
    boolean same = SenderRules.normalize(s).equals(SenderRules.normalize(d));
    ArchiveConfig.Item target = ArchiveConfig.byName(c.senders, s);
    ArchiveConfig.Item known = find(c, d);
    if (known != null && known == target) return false; // schon so zugeordnet
    if (known == null && same) return false; // nichts zu merken
    boolean changed = false;
    if (known != null) {
      // Schreibweise gehoerte bisher zu einem anderen Kurznamen: dort entfernen
      List<String> old = aliases(known);
      if (old.removeIf(a -> SenderRules.normalize(a).equals(SenderRules.normalize(d)))) {
        setAliases(known, old);
        changed = true;
      }
    }
    if (target == null) {
      target = new ArchiveConfig.Item(ArchiveConfig.newId(), s, null);
      c.senders.add(target);
      changed = true;
    }
    if (!same) {
      List<String> al = aliases(target);
      al.add(d);
      setAliases(target, al);
      changed = true;
    }
    return changed;
  }

  // ------------------------------------------------------------------ Merkmale

  private static final java.util.regex.Pattern VAT =
      java.util.regex.Pattern.compile("(?<![A-Z0-9])DE ?(\\d{3}) ?(\\d{3}) ?(\\d{3})(?! ?\\d)");
  private static final java.util.regex.Pattern EMPLOYER =
      java.util.regex.Pattern.compile("(?iu)betr(?:iebs|\\.)?-?\\s?(?:nr\\.?|nummer)\\s*(?:des\\s+)?arbeitgebers?[^\\d\\n]{0,10}(\\d{8})(?!\\d)");
  private static final java.util.regex.Pattern DOMAIN =
      java.util.regex.Pattern.compile(
          "(?i)(?<![a-z0-9.-])(?:[a-z0-9._%+-]+@|https?://)?((?:[a-z0-9-]+\\.)+(?:de|com|net|org|eu|info|at|ch|shop|io|online|bank))(?![a-z0-9.-]*[a-z0-9])");
  /** Allerwelts-Adressen: sagen nichts ueber den Absender. */
  private static final java.util.regex.Pattern COMMON =
      java.util.regex.Pattern.compile(
          "(?:gmail|googlemail|google|outlook|hotmail|live|icloud|me|gmx|web|t-online|freenet|aol|yahoo|posteo|mailbox|proton"
              + "|protonmail|paypal|apple|microsoft|facebook|instagram|youtube|twitter|linkedin|tiktok|whatsapp|europa|elster|bund|schufa|verbraucher-schlichter|gesetze-im-internet|trustpilot)\\.[a-z]+");

  /** USt-IdNr. und Internet-Domains im Text, haeufigste zuerst (USt-IdNr. immer vorn). */
  static List<String> marksIn(String text) {
    List<String> vat = new ArrayList<>();
    java.util.regex.Matcher m = VAT.matcher(text);
    while (m.find()) {
      String v = "DE" + m.group(1) + m.group(2) + m.group(3);
      if (!vat.contains(v)) vat.add(v);
    }
    java.util.Map<String, Integer> count = new java.util.LinkedHashMap<>();
    m = DOMAIN.matcher(text);
    while (m.find()) {
      String[] part = m.group(1).toLowerCase(java.util.Locale.ROOT).split("\\.");
      String d = part[part.length - 2] + "." + part[part.length - 1];
      if (part[part.length - 2].length() < 2 || COMMON.matcher(d).matches()) continue;
      count.merge(d, 1, Integer::sum);
    }
    // Meldebescheinigung: der Arbeitgeber steht nur als Betriebsnummer drauf
    m = EMPLOYER.matcher(text);
    String employer = m.find() ? "BN" + m.group(1) : "";
    List<String> domains = new ArrayList<>(count.keySet());
    domains.sort((a, b) -> count.get(b) - count.get(a));
    // Mehrere USt-IdNr.: unklar, wem welche gehoert
    List<String> out = new ArrayList<>();
    if (vat.size() == 1) out.addAll(vat);
    if (!employer.isEmpty()) out.add(employer);
    // Zwei gleich haeufige Domains: ebenfalls unklar
    if (domains.size() == 1 || domains.size() > 1 && count.get(domains.get(0)) > count.get(domains.get(1))) {
      out.add(domains.get(0));
    }
    return out;
  }

  public static List<String> marks(ArchiveConfig.Item it) {
    List<String> out = new ArrayList<>();
    JSONArray arr = it.raw.optJSONArray("marks");
    for (int i = 0; arr != null && i < arr.length(); i++) {
      String a = arr.optString(i, "").trim();
      if (!a.isEmpty() && !out.contains(a)) out.add(a);
    }
    return out;
  }

  /** Absender, dessen gelernte Merkmale im Text stehen, oder null (auch bei Widerspruch). */
  public static ArchiveConfig.Item findByMarks(ArchiveConfig c, String text) {
    for (String mark : marksIn(text)) {
      ArchiveConfig.Item hit = null;
      for (ArchiveConfig.Item it : c.senders) {
        if (!marks(it).contains(mark)) continue;
        if (hit != null) return null;
        hit = it;
      }
      if (hit != null) return hit;
    }
    return null;
  }

  /**
   * Merkmale des Textes zum Absender merken. Gehoerten sie bisher zu einem anderen Absender,
   * werden sie dort entfernt (die letzte Korrektur zaehlt). true = etwas hat sich geaendert.
   */
  public static boolean learnMarks(ArchiveConfig c, String shortName, String text) {
    String s = ArchiveConfig.clean(shortName);
    List<String> found = marksIn(text == null ? "" : text);
    if (s.isEmpty() || found.isEmpty()) return false;
    ArchiveConfig.Item target = ArchiveConfig.byName(c.senders, s);
    if (target != null && marks(target).containsAll(found)) return false;
    if (target == null) {
      if (c.senders.size() >= 140) return false; // Liste nicht ueberfuellen
      target = new ArchiveConfig.Item(ArchiveConfig.newId(), s, null);
      c.senders.add(target);
    }
    for (ArchiveConfig.Item it : c.senders) {
      List<String> old = marks(it);
      if (it != target && old.removeAll(found)) putMarks(it, old);
    }
    List<String> mine = marks(target);
    for (String f : found) if (!mine.contains(f)) mine.add(f);
    while (mine.size() > 8) mine.remove(0);
    putMarks(target, mine);
    return true;
  }

  private static void putMarks(ArchiveConfig.Item it, List<String> marks) {
    try {
      it.raw.put("marks", new JSONArray(marks));
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Bekannter Kurzname, der als eigenes Wort im Text vorkommt (der haeufigste), sonst "". */
  static String mentioned(ArchiveConfig c, String text) {
    String best = "";
    int bestCount = 0;
    for (ArchiveConfig.Item it : c.senders) {
      String n = it.name.trim();
      // Kurze Namen (XYZ) nur in Grossbuchstaben, sonst zu viele Zufallstreffer
      boolean caps = n.length() == 3 && n.equals(n.toUpperCase(java.util.Locale.GERMAN));
      if (n.length() < 4 && !caps) continue;
      java.util.regex.Matcher m =
          java.util.regex.Pattern.compile(
                  (caps ? "" : "(?iu)") + "(?<!\\p{L})" + java.util.regex.Pattern.quote(n) + "s?(?!\\p{L})")
              .matcher(text);
      int count = 0;
      while (m.find()) count++;
      if (count > bestCount) {
        bestCount = count;
        best = n;
      }
    }
    return best;
  }
}
