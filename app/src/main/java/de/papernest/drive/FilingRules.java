package de.papernest.drive;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Ablage-Regeln "Wenn ..., dann ...".
 *
 * <p>Eine Regel besteht aus Bedingungen (alle muessen passen) und einem Ziel: Ordner, optional
 * Dokumenttyp und Profil. Die oberste passende Regel gewinnt. Gespeichert in der Archiv.json unter
 * {@code rules}:
 *
 * <pre>
 * {"id": "…", "name": "Lohnabrechnung Musterfirma",
 *  "conditions": [{"field": "sender", "value": "Musterfirma"}, {"field": "text", "value": "Lohnabrechnung"}],
 *  "categoryId": "…", "typeId": "…", "profileId": "", "enabled": true}
 * </pre>
 *
 * <p>Bei "Text enthält" und "Betreff enthält" duerfen mehrere Woerter mit Komma getrennt werden:
 * dann reicht eines davon ("Lohnabrechnung, Entgeltabrechnung").
 */
public final class FilingRules {

  public static final String F_SENDER = "sender";
  public static final String F_TEXT = "text";
  public static final String F_TYPE = "type";
  public static final String F_SUBJECT = "subject";
  /** Dokumentart aus dem Standardregelwerk, z. B. "Stromabrechnung". */
  public static final String F_KIND = "kind";
  public static final String[] FIELDS = {F_SENDER, F_TEXT, F_TYPE, F_SUBJECT, F_KIND};
  public static final String[] FIELD_LABELS = {
    "Absender ist", "Text enthält", "Dokumenttyp ist", "Betreff enthält", "Dokumentart ist"
  };

  /** Eine Bedingung. */
  public static final class Condition {
    public String field = F_SENDER;
    public String value = "";

    public Condition() {}

    public Condition(String field, String value) {
      this.field = field;
      this.value = value == null ? "" : value;
    }
  }

  /** Eine Regel (Sicht auf einen Eintrag der Archiv.json). */
  public static final class Rule {
    public String id = "";
    public String name = "";
    public final List<Condition> conditions = new ArrayList<>();
    public String categoryId = "";
    public String typeId = "";
    public String profileId = "";
    public boolean enabled = true;
  }

  /** Angaben eines Dokuments, gegen die geprueft wird. */
  public static final class Input {
    public String sender = "";
    public String text = "";
    public String type = "";
    public String subject = "";
    public String kind = "";

    public Input() {}

    public Input(String sender, String text, String type, String subject) {
      this.sender = sender == null ? "" : sender;
      this.text = text == null ? "" : text;
      this.type = type == null ? "" : type;
      this.subject = subject == null ? "" : subject;
    }
  }

  private FilingRules() {}

  // ------------------------------------------------------------------ Lesen/Schreiben

  public static Rule read(ArchiveConfig.Item it) {
    Rule r = new Rule();
    r.id = it.id;
    r.name = it.name;
    JSONObject o = it.raw;
    r.categoryId = o.optString("categoryId", "");
    r.typeId = o.optString("typeId", "");
    r.profileId = o.optString("profileId", "");
    r.enabled = o.optBoolean("enabled", true);
    JSONArray arr = o.optJSONArray("conditions");
    if (arr != null) {
      for (int i = 0; i < arr.length(); i++) {
        JSONObject c = arr.optJSONObject(i);
        if (c == null) continue;
        String f = c.optString("field", F_SENDER);
        String v = c.optString("value", "").trim();
        if (v.isEmpty() || indexOf(FIELDS, f) < 0) continue;
        r.conditions.add(new Condition(f, v));
      }
    }
    return r;
  }

  public static List<Rule> all(ArchiveConfig c) {
    List<Rule> out = new ArrayList<>();
    for (ArchiveConfig.Item it : c.rules) out.add(read(it));
    return out;
  }

  /** Regel in den Eintrag schreiben (Name und Inhalt). */
  public static void write(Rule r, ArchiveConfig.Item it) {
    try {
      it.name = r.name == null ? "" : r.name.trim();
      JSONArray arr = new JSONArray();
      for (Condition c : r.conditions) {
        if (c.value == null || c.value.trim().isEmpty()) continue;
        JSONObject o = new JSONObject();
        o.put("field", c.field);
        o.put("value", c.value.trim());
        arr.put(o);
      }
      it.raw.put("conditions", arr);
      it.raw.put("categoryId", r.categoryId == null ? "" : r.categoryId);
      it.raw.put("typeId", r.typeId == null ? "" : r.typeId);
      it.raw.put("profileId", r.profileId == null ? "" : r.profileId);
      it.raw.put("enabled", r.enabled);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Neue Regel ans Ende der Liste anhaengen. */
  public static ArchiveConfig.Item add(ArchiveConfig c, Rule r) {
    ArchiveConfig.Item it = new ArchiveConfig.Item(ArchiveConfig.newId(), "", null);
    write(r, it);
    c.rules.add(it);
    r.id = it.id;
    return it;
  }

  // ------------------------------------------------------------------ Pruefen

  /** Oberste passende, aktive Regel (mit gueltigem Zielordner) oder null. */
  public static Rule match(ArchiveConfig c, Input in) {
    return match(c, in, null);
  }

  /** Wie oben. exact: true = nur Regeln mit genaueren Bedingungen, false = nur reine Absender-Regeln. */
  static Rule match(ArchiveConfig c, Input in, Boolean exact) {
    for (ArchiveConfig.Item it : c.rules) {
      Rule r = read(it);
      if (!r.enabled || r.conditions.isEmpty()) continue;
      if (exact != null && exact == onlySender(r)) continue;
      if (c.category(r.categoryId) == null) continue;
      if (matches(c, r, in)) return r;
    }
    return null;
  }

  /** Schaut die Regel nur auf den Absender? */
  static boolean onlySender(Rule r) {
    for (Condition c : r.conditions) if (!F_SENDER.equals(c.field)) return false;
    return true;
  }

  /** Passen alle Bedingungen? */
  public static boolean matches(ArchiveConfig c, Rule r, Input in) {
    if (r.conditions.isEmpty()) return false;
    for (Condition cond : r.conditions) {
      if (!matches(c, cond, in)) return false;
    }
    return true;
  }

  static boolean matches(ArchiveConfig c, Condition cond, Input in) {
    String v = cond.value == null ? "" : cond.value.trim();
    if (v.isEmpty()) return false;
    switch (cond.field) {
      case F_SENDER:
        return senderMatches(c, in.sender, v);
      case F_TYPE:
        return in.type.trim().equalsIgnoreCase(v);
      case F_SUBJECT:
        return containsAny(in.subject, v);
      case F_KIND:
        for (String k : v.split("[,;]")) {
          if (!k.trim().isEmpty() && fold(k).equals(fold(in.kind))) return true;
        }
        return false;
      case F_TEXT:
      default:
        return containsAny(in.text, v) || containsAny(in.subject, v);
    }
  }

  /**
   * Absender passt, wenn er (oder sein Kurzname) gleich ist oder mit dem Wert beginnt, z. B.
   * "Musterfirma" passt zu "Musterfirma Technik GmbH".
   */
  static boolean senderMatches(ArchiveConfig c, String sender, String value) {
    String s = SenderRules.normalize(sender);
    String v = SenderRules.normalize(value);
    if (s.isEmpty() || v.isEmpty()) return false;
    if (s.equals(v) || s.startsWith(v + " ")) return true;
    if (c != null) {
      ArchiveConfig.Item known = SenderNames.find(c, sender);
      if (known != null && SenderRules.normalize(known.name).equals(v)) return true;
    }
    return false;
  }

  /** Enthaelt der Text eines der (mit Komma getrennten) Woerter? */
  static boolean containsAny(String text, String values) {
    String t = fold(text);
    if (t.isEmpty()) return false;
    for (String part : values.split("[,;]")) {
      String p = fold(part);
      if (!p.isEmpty() && t.contains(p)) return true;
    }
    return false;
  }

  /** Klein, Umlaute ausgeschrieben, Leerraum zusammengezogen (OCR-tolerant). */
  static String fold(String s) {
    if (s == null) return "";
    String t = s.toLowerCase(Locale.GERMAN);
    t = t.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
    t = t.replaceAll("[\\s\\u00a0]+", " ").trim();
    return t;
  }

  // ------------------------------------------------------------------ Beschreiben

  /** Lesbarer Satz, z. B. "Wenn Absender ist „Musterfirma“ und … → 07 Arbeit › Lohnabrechnungen". */
  public static String describe(ArchiveConfig c, Rule r) {
    StringBuilder sb = new StringBuilder("Wenn ");
    if (r.conditions.isEmpty()) sb.append("(keine Bedingung)");
    for (int i = 0; i < r.conditions.size(); i++) {
      Condition cond = r.conditions.get(i);
      if (i > 0) sb.append(" und ");
      int fi = indexOf(FIELDS, cond.field);
      sb.append(fi >= 0 ? FIELD_LABELS[fi] : cond.field).append(" „").append(cond.value).append("“");
    }
    sb.append(" → ");
    ArchiveConfig.Item cat = c.category(r.categoryId);
    sb.append(cat != null ? c.displayPath(cat) : "(Ordner fehlt)");
    ArchiveConfig.Item type = ArchiveConfig.byId(c.types, r.typeId);
    if (type != null) sb.append(" · Typ ").append(type.name);
    ArchiveConfig.Item prof = ArchiveConfig.byId(c.profiles, r.profileId);
    if (prof != null) sb.append(" · ").append(prof.name);
    return sb.toString();
  }

  /** Vorschlag fuer einen Regelnamen aus den Bedingungen. */
  public static String suggestName(Rule r) {
    List<String> parts = new ArrayList<>();
    for (Condition cond : r.conditions) {
      String v = cond.value.split("[,;]")[0].trim();
      if (!v.isEmpty()) parts.add(v);
    }
    String n = String.join(" · ", parts);
    return n.isEmpty() ? "Neue Regel" : n.length() > 60 ? n.substring(0, 60) : n;
  }

  static int indexOf(String[] arr, String v) {
    for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
    return -1;
  }
}
