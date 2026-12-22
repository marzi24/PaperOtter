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
 *
 * <p>Seit 1.22 steht daneben unter {@code kinds} dasselbe je Absender <b>und</b> Dokumentart aus dem
 * Standardregelwerk ("musterversicherung|Kfz-Versicherung"), dazu das Betreff-Muster. "*" als
 * Absender gilt fuer alle Absender.
 */
public final class SenderRules {

  /** Gemerkte Zuordnung fuer einen Absender. */
  public static final class Rule {
    public String name = "";
    public String profileId = "";
    public String categoryId = "";
    public String typeId = "";
    public int count;
    /** Betreff-Muster, z. B. "Strom {jahr}", oder "". */
    public String subject = "";
    /** Von Hand im Standardregelwerk gewaehlt: wird nicht durch Lernen ueberschrieben. */
    public boolean fixed;
    /** Dokumentart ausgeschaltet (nur bei Absender "*"). */
    public boolean off;
    public String updated = "";
  }

  private final Map<String, Rule> rules = new LinkedHashMap<>();
  /** Schluessel "absender|Dokumentart". */
  private final Map<String, Rule> kinds = new LinkedHashMap<>();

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

  // ------------------------------------------------------------------ je Dokumentart

  /** Statt eines Absenders: gilt fuer alle. */
  public static final String ANY = "*";

  private static String kindKey(String sender, String kind) {
    return (ANY.equals(sender) ? ANY : normalize(sender)) + "|" + kind;
  }

  /** Gelerntes fuer Absender und Dokumentart oder null. */
  public Rule findKind(String sender, String kind) {
    if (kind == null || kind.isEmpty() || !ANY.equals(sender) && normalize(sender).isEmpty()) return null;
    return kinds.get(kindKey(sender, kind));
  }

  /** Ablage merken: fuer diesen Absender mit dieser Dokumentart und (nicht allgemein) fuer die Art. */
  public void learnKind(
      String sender,
      Rulebook.Kind kind,
      String profileId,
      String categoryId,
      String folderName,
      String typeId,
      String subjectTemplate,
      String nowIso) {
    if (kind == null) return;
    if (!normalize(sender).isEmpty()) {
      put(kindKey(sender, kind.name), sender.trim(), profileId, categoryId, typeId, subjectTemplate, nowIso);
    }
    // Ein Ordner, der wie der Absender heisst, passt nicht fuer andere Absender
    String folder = normalize(folderName).replaceFirst("^\\d+ ", "");
    boolean senderFolder =
        !folder.isEmpty() && (normalize(sender) + " ").startsWith(folder + " ");
    if (!kind.generic && !senderFolder) {
      Rule any = kinds.get(kindKey(ANY, kind.name));
      if (any == null || !any.fixed && !any.off) {
        put(kindKey(ANY, kind.name), ANY, "", categoryId, typeId, "", nowIso);
      }
    }
  }

  private void put(
      String key, String name, String profileId, String categoryId, String typeId, String subject, String nowIso) {
    Rule r = kinds.get(key);
    if (r == null) {
      r = new Rule();
      kinds.put(key, r);
    }
    r.name = name;
    r.profileId = profileId == null ? "" : profileId;
    r.categoryId = categoryId == null ? "" : categoryId;
    r.typeId = typeId == null ? "" : typeId;
    r.subject = subject == null ? "" : subject;
    r.count++;
    r.updated = nowIso;
  }

  /** Im Standardregelwerk von Hand gewaehlter Ordner; "" = wieder automatisch. */
  public void setKindFolder(String kind, String categoryId, String typeId, String nowIso) {
    Rule r = kindSetting(kind, nowIso);
    r.categoryId = categoryId == null ? "" : categoryId;
    r.typeId = typeId == null ? "" : typeId;
    r.fixed = !r.categoryId.isEmpty();
  }

  public void setKindOff(String kind, boolean off, String nowIso) {
    kindSetting(kind, nowIso).off = off;
  }

  private Rule kindSetting(String kind, String nowIso) {
    Rule r = kinds.get(kindKey(ANY, kind));
    if (r == null) {
      r = new Rule();
      r.name = ANY;
      kinds.put(kindKey(ANY, kind), r);
    }
    r.updated = nowIso;
    return r;
  }

  /** Namen der ausgeschalteten Dokumentarten. */
  public java.util.Set<String> offKinds() {
    java.util.Set<String> out = new java.util.HashSet<>();
    for (Map.Entry<String, Rule> e : kinds.entrySet()) {
      if (e.getValue().off && e.getKey().startsWith(ANY + "|")) out.add(e.getKey().substring(2));
    }
    return out;
  }

  /** Alles je Dokumentart: Schluessel "absender|Dokumentart". */
  public Map<String, Rule> allKinds() {
    return java.util.Collections.unmodifiableMap(kinds);
  }

  /** Zwei Staende zusammenfuehren: je Absender gilt die neuere Zuordnung. */
  public static SenderRules merge(SenderRules a, SenderRules b) {
    SenderRules out = new SenderRules();
    mergeInto(out.rules, a.rules, b.rules);
    mergeInto(out.kinds, a.kinds, b.kinds);
    return out;
  }

  private static void mergeInto(Map<String, Rule> out, Map<String, Rule> a, Map<String, Rule> b) {
    for (Map.Entry<String, Rule> e : a.entrySet()) out.put(e.getKey(), copy(e.getValue()));
    for (Map.Entry<String, Rule> e : b.entrySet()) {
      Rule mine = out.get(e.getKey());
      Rule other = e.getValue();
      if (mine == null) {
        out.put(e.getKey(), copy(other));
      } else {
        int count = Math.max(mine.count, other.count);
        if (other.updated.compareTo(mine.updated) > 0) {
          Rule c = copy(other);
          out.put(e.getKey(), c);
          mine = c;
        }
        mine.count = count;
      }
    }
  }

  private static Rule copy(Rule r) {
    Rule c = new Rule();
    c.name = r.name;
    c.profileId = r.profileId;
    c.categoryId = r.categoryId;
    c.typeId = r.typeId;
    c.count = r.count;
    c.updated = r.updated;
    c.subject = r.subject;
    c.fixed = r.fixed;
    c.off = r.off;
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
      read(o.optJSONObject("senders"), out.rules, true);
      read(o.optJSONObject("kinds"), out.kinds, false);
    } catch (JSONException e) {
      // unlesbar: leer beginnen, die Datei wird beim naechsten Speichern ersetzt
    }
    return out;
  }

  private static void read(JSONObject from, Map<String, Rule> to, boolean normalizeKey) {
    if (from == null) return;
    Iterator<String> keys = from.keys();
    while (keys.hasNext()) {
      String k = keys.next();
      JSONObject r = from.optJSONObject(k);
      if (r == null) continue;
      Rule rule = new Rule();
      rule.name = r.optString("name", k);
      rule.profileId = r.optString("profileId", "");
      rule.categoryId = r.optString("categoryId", "");
      rule.typeId = r.optString("typeId", "");
      rule.count = r.optInt("count", 1);
      rule.updated = r.optString("updated", "");
      rule.subject = r.optString("subject", "");
      rule.fixed = r.optBoolean("fixed", false);
      rule.off = r.optBoolean("off", false);
      String key = normalizeKey && !normalize(k).isEmpty() ? normalize(k) : k;
      to.put(key, rule);
    }
  }

  private static JSONObject write(Map<String, Rule> from) throws JSONException {
    JSONObject out = new JSONObject();
    for (String k : new java.util.TreeSet<>(from.keySet())) {
      Rule r = from.get(k);
      JSONObject o = new JSONObject();
      o.put("name", r.name);
      o.put("profileId", r.profileId);
      o.put("categoryId", r.categoryId);
      o.put("typeId", r.typeId);
      o.put("count", r.count);
      o.put("updated", r.updated);
      if (!r.subject.isEmpty()) o.put("subject", r.subject);
      if (r.fixed) o.put("fixed", true);
      if (r.off) o.put("off", true);
      out.put(k, o);
    }
    return out;
  }

  public String toJson() {
    try {
      JSONObject root = new JSONObject();
      root.put("version", 1);
      root.put("senders", write(rules));
      if (!kinds.isEmpty()) root.put("kinds", write(kinds));
      return root.toString(2);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }
}
