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

}
