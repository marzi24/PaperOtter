package de.papernest.drive;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Lernende Zuordnung: merkt sich je Absender, wo seine Dokumente zuletzt abgelegt wurden
 * (Profil, Kategorie, Dokumenttyp ueber die UUIDs aus der Archiv.json).
 *
 * <p>Gespeichert in Drive unter {@code .papernest/Konfiguration/Regeln.json}, damit alle Handys
 * voneinander lernen:
 *
 * <pre>
 * {"version": 1, "senders": {"stadtwerke muehlenstadt": {"name": "Stadtwerke Mühlenstadt GmbH",
 *   "profileId": "…", "categoryId": "…", "typeId": "…", "count": 3, "updated": "2026-12-13T…Z"}}}
 * </pre>
 */
public final class SenderRules {

  /** Gemerkte Zuordnung fuer einen Absender. */
  public static final class Rule {
    public String name = "";
    public String profileId = "";
    public String categoryId = "";
    public String typeId = "";
    public int count;
    public String updated = "";
  }

  private final Map<String, Rule> rules = new LinkedHashMap<>();

  public int size() {
    return rules.size();
  }

  public Map<String, Rule> all() {
    return rules;
  }

  /**
   * Einheitlicher Schluessel: klein, ohne Rechtsform und Satzzeichen, Umlaute ausgeschrieben.
   * "Stadtwerke Mühlenstadt GmbH" und "STADTWERKE MUEHLENSTADT" ergeben denselben Schluessel.
   */
  public static String normalize(String sender) {
    if (sender == null) return "";
    String s = sender.toLowerCase(Locale.GERMAN);
    s = s.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
    s = s.replaceAll("[^a-z0-9]+", " ");
    s =
        s.replaceAll(
            "\\b(gmbh|mbh|ag|kg|kgaa|co|ohg|gbr|e ?v|se|ltd|inc|und|the)\\b", " ");
    return s.replaceAll("\\s+", " ").trim();
  }

  /** Passende Regel: gleicher Schluessel, sonst einer beginnt mit dem anderen (ab 5 Zeichen). */
  public Rule find(String sender) {
    String key = normalize(sender);
    if (key.isEmpty()) return null;
    Rule exact = rules.get(key);
    if (exact != null) return exact;
    Rule best = null;
    int bestLen = 0;
    for (Map.Entry<String, Rule> e : rules.entrySet()) {
      String k = e.getKey();
      if (Math.min(k.length(), key.length()) < 5) continue;
      if ((key.startsWith(k + " ") || k.startsWith(key + " ")) && k.length() > bestLen) {
        best = e.getValue();
        bestLen = k.length();
      }
    }
    return best;
  }

  /** Zuordnung merken (beim Speichern eines Dokuments). */
  public void learn(
      String sender, String profileId, String categoryId, String typeId, String nowIso) {
    String key = normalize(sender);
    if (key.isEmpty()) return;
    Rule r = rules.get(key);
    if (r == null) {
      r = new Rule();
      rules.put(key, r);
    }
    r.name = sender.trim();
    r.profileId = profileId == null ? "" : profileId;
    r.categoryId = categoryId == null ? "" : categoryId;
    r.typeId = typeId == null ? "" : typeId;
    r.count++;
    r.updated = nowIso;
  }

  /** Zwei Staende zusammenfuehren: je Absender gilt die neuere Zuordnung. */
  public static SenderRules merge(SenderRules a, SenderRules b) {
    SenderRules out = new SenderRules();
    for (Map.Entry<String, Rule> e : a.rules.entrySet()) out.rules.put(e.getKey(), copy(e.getValue()));
    for (Map.Entry<String, Rule> e : b.rules.entrySet()) {
      Rule mine = out.rules.get(e.getKey());
      Rule other = e.getValue();
      if (mine == null) {
        out.rules.put(e.getKey(), copy(other));
      } else {
        int count = Math.max(mine.count, other.count);
        if (other.updated.compareTo(mine.updated) > 0) {
          Rule c = copy(other);
          out.rules.put(e.getKey(), c);
          mine = c;
        }
        mine.count = count;
      }
    }
    return out;
  }

  private static Rule copy(Rule r) {
    Rule c = new Rule();
    c.name = r.name;
    c.profileId = r.profileId;
    c.categoryId = r.categoryId;
    c.typeId = r.typeId;
    c.count = r.count;
    c.updated = r.updated;
    return c;
  }

  public boolean sameAs(SenderRules other) {
    return other != null && toJson().equals(other.toJson());
  }

  // ------------------------------------------------------------------ JSON

  public static SenderRules parse(String json) {
    SenderRules out = new SenderRules();
    if (json == null || json.trim().isEmpty()) return out;
    try {
      JSONObject o = new JSONObject(json);
      JSONObject senders = o.optJSONObject("senders");
      if (senders == null) return out;
      Iterator<String> keys = senders.keys();
      while (keys.hasNext()) {
        String k = keys.next();
        JSONObject r = senders.optJSONObject(k);
        if (r == null) continue;
        Rule rule = new Rule();
        rule.name = r.optString("name", k);
        rule.profileId = r.optString("profileId", "");
        rule.categoryId = r.optString("categoryId", "");
        rule.typeId = r.optString("typeId", "");
        rule.count = r.optInt("count", 1);
        rule.updated = r.optString("updated", "");
        out.rules.put(normalize(k).isEmpty() ? k : normalize(k), rule);
      }
    } catch (JSONException e) {
      // unlesbar: leer beginnen, die Datei wird beim naechsten Speichern ersetzt
    }
    return out;
  }

  public String toJson() {
    try {
      JSONObject senders = new JSONObject();
      for (String k : new java.util.TreeSet<>(rules.keySet())) {
        Rule r = rules.get(k);
        JSONObject o = new JSONObject();
        o.put("name", r.name);
        o.put("profileId", r.profileId);
        o.put("categoryId", r.categoryId);
        o.put("typeId", r.typeId);
        o.put("count", r.count);
        o.put("updated", r.updated);
        senders.put(k, o);
      }
      JSONObject root = new JSONObject();
      root.put("version", 1);
      root.put("senders", senders);
      return root.toString(2);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }
}
