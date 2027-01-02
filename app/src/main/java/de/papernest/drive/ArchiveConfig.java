package de.papernest.drive;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Archiv-Konfiguration ({@code .papernest/Konfiguration/Archiv.json}), das "Ablage-Profil".
 *
 * <pre>
 * {
 *   "version": 2,
 *   "id": "UUID des Archivs",
 *   "nameScheme": "{datum} {typ} {absender} {betreff}",
 *   "profiles":   [ {"id": "UUID", "name": "Alex"}, ..., {"id": "UUID", "name": "Haushalt"} ],
 *   "categories": [ {"id": "UUID", "name": "07 Arbeit"},
 *                   {"id": "UUID", "name": "Lohnabrechnungen", "parent": "UUID von 07 Arbeit",
 *                    "sub": "year", "scheme": "{monat} {typ} {absender}"}, ... ],
 *   "types":      [ {"id": "UUID", "name": "Rechnung", "education": false,
 *                    "extra": "Rechnungsnummer,Kundennummer,Fälligkeit"}, ... ],
 *   "rules":      [ {"id": "UUID", "name": "Lohnabrechnung Musterfirma", "conditions": [...],
 *                    "categoryId": "…", "typeId": "…"} ],          (siehe FilingRules)
 *   "senders":    [ {"id": "UUID", "name": "Musterfirma", "aliases": ["Musterfirma Technik GmbH"]} ]
 * }
 * </pre>
 *
 * <p>Version 1 (PaperNest 0.2.1) kannte nur eine flache Liste von Kategorien. Seit Version 2 sind
 * Kategorien Ordner in einem Baum ({@code parent}), und es gibt Regeln, Absender-Kurznamen und ein
 * Namensschema. Version-1-Dateien werden beim Lesen uebernommen.
 *
 * <p>Jeder Eintrag hat eine feste UUID. Ordner und Dokumente verweisen auf diese UUID, nicht auf den
 * Namen. Dadurch kann ein Profil oder eine Kategorie umbenannt werden, ohne dass die Zuordnung
 * verloren geht.
 */
public final class ArchiveConfig {

  public static final int VERSION = 2;
  public static final String HOUSEHOLD = "Haushalt";
  public static final String DEFAULT_CATEGORIES =
      "00 Eingang|01 Persönliches|02 Wohnen|03 Mobilität|04 Banken und Geldanlagen|05 Versicherungen"
          + "|06 Gesundheit|07 Beruf|08 Bildung|09 Einkäufe|10 Behörden und Steuern|11 Sonstiges";
  public static final String DEFAULT_TYPES =
      "Rechnung|Brief|Kassenbon|Vertrag|Bescheinigung|Ausdruck|Allgemeines Dokument|Notizen"
          + "|Manuskript|Zusammenfassung|Übungen|Lösungen|Vorlesungsunterlagen|Klausur|Lernunterlagen";
  /** Dateiname, wenn nichts anderes eingestellt ist (wie bisher: Datum Absender Betreff). */
  public static final String DEFAULT_SCHEME = "{datum} {betreff} {absender}";

  /** Automatische Unterordner einer Kategorie. */
  public static final String SUB_NONE = "";
  public static final String SUB_YEAR = "year";
  public static final String SUB_PROFILE = "profile";
  public static final String SUB_PROFILE_YEAR = "profileYear";
  public static final String[] SUBS = {SUB_NONE, SUB_YEAR, SUB_PROFILE, SUB_PROFILE_YEAR};
  public static final String[] SUB_LABELS = {"Keine", "Pro Jahr", "Pro Person", "Pro Person › Jahr"};

  /** Maximale Eintraege je Liste (wie im Original). */
  private static final int MAX_ITEMS = 150;
  /** Ordner duerfen mehr sein (eingelesene Strukturen). */
  public static final int MAX_CATEGORIES = 2000;
  /** Hoechstzahl Profile, die man in der App anlegen kann. */
  public static final int MAX_PROFILES = 10;
  /** Maximale Laenge eines Namens (wie im Original). */
  private static final int MAX_NAME = 80;

  /** Ein Profil, eine Kategorie (Ordner), ein Dokumenttyp, eine Regel oder ein Absender. */
  public static final class Item {
    public final String id;
    public String name;
    /** Kategorie: Unterordner "Kurs" moeglich (im Original: 08 Bildung). */
    public boolean course;
    /** Alte Erweiterung (Version 1): Unterordner je Jahr. Seit Version 2: {@link #sub}. */
    public boolean years;
    /** Kategorie: UUID des uebergeordneten Ordners, leer = oberste Ebene. */
    public String parent = "";
    /** Kategorie: automatische Unterordner ({@link #SUBS}). */
    public String sub = SUB_NONE;
    /** Kategorie: eigenes Namensschema (leer = vom uebergeordneten Ordner bzw. global). */
    public String scheme = "";
    /** Dokumenttyp: Lernunterlage. */
    public boolean education;
    /** Zusaetzliche Felder des Dokumenttyps (z. B. Rechnungsnummer). */
    public final List<String> extra = new ArrayList<>();
    /**
     * Ausgeblendet: erscheint nicht mehr in der Auswahl, bleibt aber erhalten, damit alte
     * Dokumente ihre Zuordnung behalten (Erweiterung von PaperOtter, das Original ignoriert es).
     */
    public boolean hidden;
    /** Unbekannte Felder aus der Datei, damit beim Speichern nichts verloren geht. */
    final JSONObject raw;

    public Item(String id, String name, JSONObject raw) {
      this.id = id;
      this.name = name;
      this.raw = raw != null ? raw : new JSONObject();
    }

    @Override
    public String toString() {
      return name;
    }
  }

  public int version = VERSION;
  public String id;
  /** Globales Namensschema fuer Dateinamen (leer = {@link #DEFAULT_SCHEME}). */
  public String nameScheme = "";
  public final List<Item> profiles = new ArrayList<>();
  public final List<Item> categories = new ArrayList<>();
  public final List<Item> types = new ArrayList<>();
  /** Ablage-Regeln "Wenn ..., dann ..." (Inhalt siehe {@link FilingRules}). */
  public final List<Item> rules = new ArrayList<>();
  /** Absender mit Kurzname und Schreibweisen (Inhalt siehe {@link SenderNames}). */
  public final List<Item> senders = new ArrayList<>();
  private JSONObject raw = new JSONObject();

  private ArchiveConfig() {}

  // ------------------------------------------------------------------ Anlegen

  /** Neue Konfiguration wie bei der Ersteinrichtung im Original. */
  public static ArchiveConfig fresh(String profile1, String profile2) {
    ArchiveConfig c = new ArchiveConfig();
    c.id = newId();
    for (String p : new String[] {profile1, profile2, HOUSEHOLD}) {
      c.profiles.add(new Item(newId(), clean(p), null));
    }
    for (String n : DEFAULT_CATEGORIES.split("[|]")) {
      Item it = new Item(newId(), n, null);
      it.course = n.startsWith("08");
      c.categories.add(it);
    }
    String[] typeNames = DEFAULT_TYPES.split("[|]");
    for (int i = 0; i < typeNames.length; i++) {
      Item it = new Item(newId(), typeNames[i], null);
      it.education = i >= 7; // ab "Notizen": Lernunterlagen
      String extra =
          it.education
              ? "Semester,Dozent,Modul"
              : typeNames[i].equals("Rechnung") ? "Rechnungsnummer,Kundennummer,Fälligkeit" : "Anmerkung";
      Collections.addAll(it.extra, extra.split(","));
      c.types.add(it);
    }
    return c;
  }

  public static String newId() {
    return UUID.randomUUID().toString();
  }

  // ------------------------------------------------------------------ Lesen und pruefen

  static final int KIND_PROFILE = 0;
  static final int KIND_CATEGORY = 1;
  static final int KIND_TYPE = 2;
  static final int KIND_RULE = 3;
  static final int KIND_SENDER = 4;

  /** Liest und prueft eine Archiv.json. Wirft eine Ausnahme mit verstaendlicher Meldung. */
  public static ArchiveConfig parse(String json) throws InvalidException {
    try {
      JSONObject o = new JSONObject(json);
      ArchiveConfig c = new ArchiveConfig();
      c.raw = o;
      int v = o.getInt("version");
      if (v != 1 && v != VERSION) {
        throw new InvalidException("Archiv-Version " + v + " wird nicht unterstützt");
      }
      c.version = VERSION;
      c.id = canonicalUuid(o.getString("id"), "Archiv-ID");
      c.nameScheme = o.optString("nameScheme", "");
      Set<String> ids = new HashSet<>();
      ids.add(c.id);
      readList(o, "profiles", c.profiles, ids, KIND_PROFILE, true);
      readList(o, "categories", c.categories, ids, KIND_CATEGORY, true);
      readList(o, "types", c.types, ids, KIND_TYPE, true);
      readList(o, "rules", c.rules, ids, KIND_RULE, false);
      readList(o, "senders", c.senders, ids, KIND_SENDER, false);
      c.normalizeTree();
      checkSiblingNames(c.categories);
      return c;
    } catch (JSONException e) {
      throw new InvalidException("Archiv.json ist kein gültiges JSON: " + e.getMessage());
    }
  }

  private static void readList(
      JSONObject o, String key, List<Item> out, Set<String> ids, int kind, boolean required)
      throws JSONException, InvalidException {
    JSONArray arr = required ? o.getJSONArray(key) : o.optJSONArray(key);
    if (arr == null) return;
    if (required && arr.length() == 0) throw new InvalidException("Liste \"" + key + "\" ist leer");
    int max = kind == KIND_CATEGORY ? MAX_CATEGORIES : kind >= KIND_RULE ? 1000 : MAX_ITEMS;
    if (arr.length() > max) throw new InvalidException("Liste \"" + key + "\" ist zu lang");
    boolean uniqueNames = kind == KIND_PROFILE || kind == KIND_TYPE;
    Set<String> names = new HashSet<>();
    for (int i = 0; i < arr.length(); i++) {
      JSONObject it = arr.getJSONObject(i);
      String name = it.optString("name", "");
      if (kind < KIND_RULE && (name.isEmpty() || !clean(name).equals(name))) {
        throw new InvalidException("Ungültiger Name in \"" + key + "\": " + name);
      }
      if (uniqueNames && !names.add(name.toLowerCase(Locale.ROOT))) {
        throw new InvalidException("Name doppelt in \"" + key + "\": " + name);
      }
      String id = canonicalUuid(it.getString("id"), "ID von " + name);
      if (!ids.add(id)) throw new InvalidException("ID doppelt: " + id);
      Item item = new Item(id, name, it);
      item.course = it.optBoolean("course");
      item.years = it.optBoolean("years");
      item.hidden = it.optBoolean("hidden");
      item.education = it.optBoolean("education");
      if (kind == KIND_CATEGORY) {
        item.parent = it.optString("parent", "");
        item.sub = it.optString("sub", item.years ? SUB_YEAR : SUB_NONE);
        if (!java.util.Arrays.asList(SUBS).contains(item.sub)) item.sub = SUB_NONE;
        item.years = SUB_YEAR.equals(item.sub);
        item.scheme = it.optString("scheme", "");
      }
      String extra = it.optString("extra", "");
      for (String e : extra.split(",")) {
        if (!e.trim().isEmpty()) item.extra.add(e.trim());
      }
      out.add(item);
    }
  }

  /** Ordnernamen muessen nur unter demselben uebergeordneten Ordner eindeutig sein. */
  private static void checkSiblingNames(List<Item> cats) throws InvalidException {
    Set<String> seen = new HashSet<>();
    for (Item it : cats) {
      if (!seen.add(it.parent + "/" + it.name.toLowerCase(Locale.ROOT))) {
        throw new InvalidException("Ordner doppelt am selben Ort: " + it.name);
      }
    }
  }

  /** Verweise auf fehlende Ordner und Kreise aufloesen (solche Ordner kommen nach oben). */
  void normalizeTree() {
    Map<String, Item> byId = new HashMap<>();
    for (Item it : categories) byId.put(it.id, it);
    for (Item it : categories) {
      if (it.parent == null) it.parent = "";
      if (!it.parent.isEmpty() && !byId.containsKey(it.parent)) it.parent = "";
    }
    for (Item it : categories) {
      Set<String> visited = new HashSet<>();
      Item cur = it;
      while (cur != null && !cur.parent.isEmpty()) {
        if (!visited.add(cur.id)) {
          it.parent = ""; // Kreis
          break;
        }
        cur = byId.get(cur.parent);
      }
    }
  }

  private static String canonicalUuid(String s, String what) throws InvalidException {
    try {
      return UUID.fromString(s).toString();
    } catch (IllegalArgumentException e) {
      throw new InvalidException(what + " ist keine gültige UUID: " + s);
    }
  }

  /** Fehler in der Archiv.json. */
  public static final class InvalidException extends Exception {
    public InvalidException(String msg) {
      super(msg);
    }
  }

  // ------------------------------------------------------------------ Schreiben

  public String toJson() {
    try {
      return toJsonObject().toString(2);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  JSONObject toJsonObject() throws JSONException {
    JSONObject o = new JSONObject(raw.toString()); // unbekannte Felder behalten
    o.put("version", VERSION);
    o.put("id", id);
    if (nameScheme != null && !nameScheme.trim().isEmpty()) o.put("nameScheme", nameScheme.trim());
    else o.remove("nameScheme");
    o.put("profiles", writeList(profiles, KIND_PROFILE));
    o.put("categories", writeList(categories, KIND_CATEGORY));
    o.put("types", writeList(types, KIND_TYPE));
    o.put("rules", writeList(rules, KIND_RULE));
    o.put("senders", writeList(senders, KIND_SENDER));
    return o;
  }

  private static JSONArray writeList(List<Item> list, int kind) throws JSONException {
    JSONArray arr = new JSONArray();
    for (Item it : list) arr.put(itemJson(it, kind));
    return arr;
  }

  static JSONObject itemJson(Item it, int kind) throws JSONException {
    JSONObject o = new JSONObject(it.raw.toString());
    o.put("id", it.id);
    o.put("name", it.name);
    if (kind == KIND_CATEGORY) {
      if (it.course) o.put("course", true);
      else o.remove("course");
      // "years" (alte Schreibweise) gilt weiter, wenn kein anderer Unterordner gewaehlt ist
      String sub = it.sub == null ? SUB_NONE : it.sub;
      if (it.years && SUB_NONE.equals(sub)) sub = SUB_YEAR;
      // "years" bleibt fuer aeltere App-Versionen erhalten
      if (SUB_YEAR.equals(sub)) o.put("years", true);
      else o.remove("years");
      putOrRemove(o, "parent", it.parent);
      putOrRemove(o, "sub", sub);
      putOrRemove(o, "scheme", it.scheme);
    }
    if (kind == KIND_TYPE) {
      o.put("education", it.education);
      o.put("extra", String.join(",", it.extra));
    }
    if (kind <= KIND_TYPE) {
      if (it.hidden) o.put("hidden", true);
      else o.remove("hidden");
    }
    return o;
  }

  private static void putOrRemove(JSONObject o, String key, String value) throws JSONException {
    if (value != null && !value.isEmpty()) o.put(key, value);
    else o.remove(key);
  }

  /** Vergleichbarer Text eines Eintrags (fuer das Zusammenfuehren). */
  static String itemKey(Item it, int kind) {
    try {
      JSONObject o = itemJson(it, kind);
      // Schluessel sortieren, damit die Reihenfolge der Felder keine Rolle spielt
      java.util.TreeMap<String, String> m = new java.util.TreeMap<>();
      java.util.Iterator<String> keys = o.keys();
      while (keys.hasNext()) {
        String k = keys.next();
        m.put(k, String.valueOf(o.get(k)));
      }
      return m.toString();
    } catch (JSONException e) {
      return it.id + it.name;
    }
  }

  // ------------------------------------------------------------------ Suchen

  public static Item byId(List<Item> list, String id) {
    if (id == null) return null;
    for (Item it : list) if (it.id.equals(id)) return it;
    return null;
  }

  public static Item byName(List<Item> list, String name) {
    if (name == null) return null;
    for (Item it : list) if (it.name.equalsIgnoreCase(name.trim())) return it;
    return null;
  }

  public static int indexOf(List<Item> list, String id) {
    for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) return i;
    return -1;
  }

  public static String[] names(List<Item> list) {
    String[] out = new String[list.size()];
    for (int i = 0; i < out.length; i++) out[i] = list.get(i).name;
    return out;
  }

  /** Die ersten zwei Nicht-Haushalt-Profile (fuer die Profilerkennung im Text). */
  public String[] profileNames() {
    return names(profiles);
  }

  /** Profil umbenennen (UUID bleibt). */
  public void renameProfile(int index, String newName) throws InvalidException {
    rename(profiles, index, newName);
  }

  /** Eintrag umbenennen (UUID bleibt). Fuer Ordner {@link #renameCategory} nehmen. */
  public static void rename(List<Item> list, int index, String newName) throws InvalidException {
    String n = clean(newName);
    if (n.isEmpty()) throw new InvalidException("Name ist leer");
    for (int i = 0; i < list.size(); i++) {
      if (i != index && list.get(i).name.equalsIgnoreCase(n)) {
        throw new InvalidException("Name schon vergeben: " + n);
      }
    }
    list.get(index).name = n;
  }

  /** Neuen Eintrag mit neuer UUID anhaengen. Fuer Ordner {@link #addCategory} nehmen. */
  public static Item add(List<Item> list, String name) throws InvalidException {
    String n = clean(name);
    if (n.isEmpty()) throw new InvalidException("Name ist leer");
    if (byName(list, n) != null) throw new InvalidException("Name schon vergeben: " + n);
    if (list.size() >= MAX_ITEMS) throw new InvalidException("Zu viele Einträge");
    Item it = new Item(newId(), n, null);
    list.add(it);
    return it;
  }

  /** Neues Profil anlegen (hoechstens {@link #MAX_PROFILES}). */
  public Item addProfile(String name) throws InvalidException {
    if (profiles.size() >= MAX_PROFILES) {
      throw new InvalidException("Höchstens " + MAX_PROFILES + " Profile möglich");
    }
    return add(profiles, name);
  }

  /**
   * Eintrag endgueltig aus der Liste nehmen. Es muss mindestens ein sichtbarer Eintrag bleiben.
   * Ordner und Dokumente in Drive/auf dem NAS bleiben unberuehrt.
   */
  public static Item remove(List<Item> list, int index) throws InvalidException {
    Item it = list.get(index);
    boolean otherVisible = false;
    for (Item o : list) if (o != it && !o.hidden) otherVisible = true;
    if (!otherVisible) throw new InvalidException("Der letzte sichtbare Eintrag kann nicht gelöscht werden");
    list.remove(index);
    return it;
  }

  /** Nur sichtbare Eintraege; {@code keepId} bleibt auch ausgeblendet dabei (z. B. beim Bearbeiten). */
  public static List<Item> visible(List<Item> list, String keepId) {
    List<Item> out = new ArrayList<>();
    for (Item it : list) if (!it.hidden || it.id.equals(keepId)) out.add(it);
    return out;
  }

  // ------------------------------------------------------------------ Ordnerbaum

  /** Ein Ordner mit seiner Tiefe im Baum (0 = oberste Ebene). */
  public static final class Node {
    public final Item item;
    public final int depth;

    Node(Item item, int depth) {
      this.item = item;
      this.depth = depth;
    }
  }

  public Item category(String catId) {
    return byId(categories, catId);
  }

  /** Direkte Unterordner (leer = oberste Ebene), in der Reihenfolge der Liste. */
  public List<Item> children(String parentId) {
    String p = parentId == null ? "" : parentId;
    List<Item> out = new ArrayList<>();
    for (Item it : categories) if (it.parent.equals(p)) out.add(it);
    return out;
  }

  public boolean hasChildren(Item it) {
    for (Item c : categories) if (c.parent.equals(it.id)) return true;
    return false;
  }

  /** Alle Ordner in Baum-Reihenfolge (Tiefensuche). */
  public List<Node> tree() {
    List<Node> out = new ArrayList<>();
    addTree(out, "", 0, new HashSet<>());
    return out;
  }

  private void addTree(List<Node> out, String parentId, int depth, Set<String> seen) {
    for (Item it : children(parentId)) {
      if (!seen.add(it.id)) continue;
      out.add(new Node(it, depth));
      addTree(out, it.id, depth + 1, seen);
    }
  }

  /** Ordnerkette von oben bis zu diesem Ordner. */
  public List<Item> chain(Item cat) {
    List<Item> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    Item cur = cat;
    while (cur != null && seen.add(cur.id)) {
      out.add(0, cur);
      cur = cur.parent.isEmpty() ? null : category(cur.parent);
    }
    return out;
  }

  /** Lesbarer Pfad, z. B. "07 Arbeit › Lohnabrechnungen". */
  public String displayPath(Item cat) {
    if (cat == null) return "";
    List<String> names = new ArrayList<>();
    for (Item it : chain(cat)) names.add(it.name);
    return String.join(" › ", names);
  }

  /** Ist {@code it} gleich {@code ancestor} oder liegt darunter? */
  public boolean isWithin(Item it, Item ancestor) {
    for (Item c : chain(it)) if (c.id.equals(ancestor.id)) return true;
    return false;
  }

  /** Waehlbare Ordner (nicht ausgeblendet) in Baum-Reihenfolge; {@code keepId} immer dabei. */
  public List<Item> selectableCategories(String keepId) {
    List<Item> out = new ArrayList<>();
    for (Node n : tree()) if (!n.item.hidden || n.item.id.equals(keepId)) out.add(n.item);
    if (out.isEmpty() && !categories.isEmpty()) out.add(categories.get(0));
    return out;
  }

  /** Namensschema fuer einen Ordner: eigenes, sonst vom naechsten uebergeordneten, sonst global. */
  public String effectiveScheme(Item cat) {
    if (cat != null) {
      List<Item> ch = chain(cat);
      for (int i = ch.size() - 1; i >= 0; i--) {
        String s = ch.get(i).scheme;
        if (s != null && !s.trim().isEmpty()) return s.trim();
      }
    }
    return nameScheme != null && !nameScheme.trim().isEmpty() ? nameScheme.trim() : DEFAULT_SCHEME;
  }

  /**
   * Liegen in diesem Ordner schon Jahresordner ("2024", "2025"), gehoert das Dokument in den
   * passenden. Es zaehlt das Jahr, um das es geht ("Einkommensteuerbescheid 2025"), sonst das des
   * Datums. "" = keine Jahresordner oder im Ablage-Profil ausdruecklich geregelt.
   */
  public static String yearFolder(ArchiveConfig c, Item folder, String subject, java.time.LocalDate date) {
    if (c == null || folder == null || folder.years || folder.sub != null && !SUB_NONE.equals(folder.sub)) return "";
    int n = 0;
    for (Item it : c.categories) if (folder.id.equals(it.parent) && it.name.matches("(?:19|20)\\d{2}")) n++;
    if (n < 2) return "";
    java.util.regex.Matcher m =
        java.util.regex.Pattern.compile("(?:^|.* )((?:19|20)\\d{2})$").matcher(subject == null ? "" : subject.trim());
    if (m.matches()) return m.group(1);
    return date == null ? "" : String.valueOf(date.getYear());
  }

  private Item siblingNamed(String parentId, String name, Item except) {
    for (Item it : children(parentId)) {
      if (it != except && it.name.equalsIgnoreCase(name)) return it;
    }
    return null;
  }

  /** Neuen Ordner anlegen (unter {@code parentId}, leer = oberste Ebene). */
  public Item addCategory(String name, String parentId) throws InvalidException {
    String n = clean(name);
    String p = parentId == null ? "" : parentId;
    if (n.isEmpty()) throw new InvalidException("Name ist leer");
    if (!p.isEmpty() && category(p) == null) throw new InvalidException("Übergeordneter Ordner fehlt");
    if (siblingNamed(p, n, null) != null) throw new InvalidException("Ordner gibt es hier schon: " + n);
    if (categories.size() >= MAX_CATEGORIES) throw new InvalidException("Zu viele Ordner");
    Item it = new Item(newId(), n, null);
    it.parent = p;
    // hinter dem letzten Ordner dieses Zweigs einfuegen, damit die Liste geordnet bleibt
    int insertAt = categories.size();
    if (!p.isEmpty()) {
      Item parent = category(p);
      int last = categories.indexOf(parent);
      for (int i = 0; i < categories.size(); i++) {
        if (isWithin(categories.get(i), parent)) last = Math.max(last, i);
      }
      insertAt = last + 1;
    }
    categories.add(insertAt, it);
    return it;
  }

  public void renameCategory(Item it, String newName) throws InvalidException {
    String n = clean(newName);
    if (n.isEmpty()) throw new InvalidException("Name ist leer");
    if (siblingNamed(it.parent, n, it) != null) throw new InvalidException("Ordner gibt es hier schon: " + n);
    it.name = n;
  }

  /** Ordner unter einen anderen Ordner verschieben (leer = oberste Ebene). */
  public void moveCategory(Item it, String newParentId) throws InvalidException {
    String p = newParentId == null ? "" : newParentId;
    if (!p.isEmpty()) {
      Item np = category(p);
      if (np == null) throw new InvalidException("Zielordner fehlt");
      if (isWithin(np, it)) throw new InvalidException("Ein Ordner kann nicht in sich selbst liegen");
    }
    if (siblingNamed(p, it.name, it) != null) throw new InvalidException("Dort gibt es schon „" + it.name + "“");
    it.parent = p;
    // ans Ende des neuen Zweigs stellen
    categories.remove(it);
    int insertAt = categories.size();
    if (!p.isEmpty()) {
      Item parent = category(p);
      int last = categories.indexOf(parent);
      for (int i = 0; i < categories.size(); i++) {
        if (isWithin(categories.get(i), parent)) last = Math.max(last, i);
      }
      insertAt = last + 1;
    }
    categories.add(insertAt, it);
  }

  /** Mit dem vorigen (-1) bzw. naechsten (+1) Ordner derselben Ebene tauschen. */
  public boolean moveAmongSiblings(Item it, int dir) {
    List<Item> sib = children(it.parent);
    int i = sib.indexOf(it);
    int j = i + dir;
    if (i < 0 || j < 0 || j >= sib.size()) return false;
    Item other = sib.get(j);
    int a = categories.indexOf(it);
    int b = categories.indexOf(other);
    categories.set(a, other);
    categories.set(b, it);
    return true;
  }

  /** Ordner loeschen (nur ohne Unterordner; mindestens ein sichtbarer bleibt). */
  public void removeCategory(Item it) throws InvalidException {
    if (hasChildren(it)) throw new InvalidException("Erst die Unterordner löschen oder verschieben");
    remove(categories, categories.indexOf(it));
  }

  /** Prueft die Konfiguration wie das Original und zusaetzlich: je Liste ein sichtbarer Eintrag. */
  public void validate() throws InvalidException {
    parse(toJson());
    checkVisible(profiles, "Profile");
    checkVisible(categories, "Kategorien");
    checkVisible(types, "Dokumenttypen");
  }

  private static void checkVisible(List<Item> list, String what) throws InvalidException {
    for (Item it : list) if (!it.hidden) return;
    throw new InvalidException("Mindestens ein Eintrag bei " + what + " muss sichtbar bleiben");
  }

  public ArchiveConfig copy() {
    try {
      return parse(toJson());
    } catch (InvalidException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Gleicher Inhalt (Reihenfolge der Felder egal)? */
  public boolean sameAs(ArchiveConfig other) {
    return other != null && canonical().equals(other.canonical());
  }

  private String canonical() {
    StringBuilder sb = new StringBuilder(id).append(version).append('|').append(nameScheme);
    for (Item it : profiles) sb.append('|').append(itemKey(it, KIND_PROFILE));
    for (Item it : categories) sb.append('|').append(itemKey(it, KIND_CATEGORY));
    for (Item it : types) sb.append('|').append(itemKey(it, KIND_TYPE));
    for (Item it : rules) sb.append("|r").append(itemKey(it, KIND_RULE));
    for (Item it : senders) sb.append("|s").append(itemKey(it, KIND_SENDER));
    return sb.toString();
  }

  // ------------------------------------------------------------------ Zusammenfuehren

  /**
   * Fuehrt eigene Aenderungen mit Aenderungen von anderswo zusammen (3-Wege-Vergleich ueber die
   * UUIDs). {@code base} ist der Stand, auf dem beide Seiten aufgebaut haben.
   *
   * <ul>
   *   <li>Nur eine Seite hat einen Eintrag geaendert: diese Aenderung gilt.
   *   <li>Beide haben ihn geaendert: die eigene Aenderung gilt.
   *   <li>Neue Eintraege beider Seiten bleiben erhalten (eigene hinten angehaengt).
   *   <li>Gleicher Name bei verschiedenen UUIDs: der eigene bekommt " 2" angehaengt.
   *   <li>Eigene Loeschungen gelten, ausser der Eintrag wurde anderswo inzwischen geaendert.
   * </ul>
   */
  public static ArchiveConfig merge(ArchiveConfig base, ArchiveConfig local, ArchiveConfig remote) {
    ArchiveConfig out = remote.copy();
    mergeList(base.profiles, local.profiles, out.profiles, KIND_PROFILE);
    mergeList(base.categories, local.categories, out.categories, KIND_CATEGORY);
    mergeList(base.types, local.types, out.types, KIND_TYPE);
    mergeList(base.rules, local.rules, out.rules, KIND_RULE);
    mergeList(base.senders, local.senders, out.senders, KIND_SENDER);
    if (!String.valueOf(local.nameScheme).equals(String.valueOf(base.nameScheme))) {
      out.nameScheme = local.nameScheme;
    }
    out.normalizeTree();
    return out;
  }

  private static void mergeList(List<Item> base, List<Item> local, List<Item> out, int kind) {
    // Eigene Loeschungen uebernehmen (nur wenn anderswo nicht inzwischen geaendert)
    for (Item b : base) {
      if (byId(local, b.id) != null) continue;
      Item theirs = byId(out, b.id);
      if (theirs != null && itemKey(theirs, kind).equals(itemKey(b, kind))) out.remove(theirs);
    }
    for (Item mine : local) {
      Item before = byId(base, mine.id);
      Item theirs = byId(out, mine.id);
      boolean changedByMe = before == null || !itemKey(before, kind).equals(itemKey(mine, kind));
      if (!changedByMe) continue; // nichts Eigenes: Stand von anderswo behalten
      Item copy = copyItem(mine, kind);
      if (theirs != null) {
        out.set(out.indexOf(theirs), copy);
      } else {
        out.add(copy); // neu angelegt: aufnehmen
      }
      if (kind >= KIND_RULE) continue; // Regeln/Absender duerfen gleich heissen
      // Namenskonflikt mit einem anderen Eintrag aufloesen (Ordner: nur am selben Ort)
      String name = copy.name;
      for (int n = 2; hasOtherWithName(out, copy, name, kind) && n < 100; n++) {
        name = clean(copy.name + " " + n);
      }
      copy.name = name;
    }
    // Reihenfolge: eigene Sortierung uebernehmen, soweit sich nur die Reihenfolge geaendert hat
    List<String> baseOrder = new ArrayList<>();
    for (Item it : base) baseOrder.add(it.id);
    List<String> localOrder = new ArrayList<>();
    for (Item it : local) if (baseOrder.contains(it.id)) localOrder.add(it.id);
    List<String> baseKnown = new ArrayList<>();
    for (String id : baseOrder) if (localOrder.contains(id)) baseKnown.add(id);
    if (!localOrder.equals(baseKnown)) {
      out.sort(
          (a, b) -> {
            int ia = localIndex(local, a.id);
            int ib = localIndex(local, b.id);
            return Integer.compare(ia, ib);
          });
    }
  }

  private static int localIndex(List<Item> local, String id) {
    for (int i = 0; i < local.size(); i++) if (local.get(i).id.equals(id)) return i;
    return Integer.MAX_VALUE; // nur anderswo bekannt: ans Ende
  }

  private static boolean hasOtherWithName(List<Item> list, Item self, String name, int kind) {
    for (Item it : list) {
      if (it == self || !it.name.equalsIgnoreCase(name)) continue;
      if (kind == KIND_CATEGORY && !it.parent.equals(self.parent)) continue;
      return true;
    }
    return false;
  }

  static Item copyItem(Item src, int kind) {
    try {
      JSONObject o = itemJson(src, kind);
      Item it = new Item(src.id, src.name, o);
      it.course = src.course;
      it.years = src.years;
      it.parent = src.parent;
      it.sub = src.sub;
      it.scheme = src.scheme;
      it.education = src.education;
      it.hidden = src.hidden;
      it.extra.addAll(src.extra);
      return it;
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  // ------------------------------------------------------------------ Namen bereinigen

  /** Wie Store.clean im Original: verbotene Zeichen raus, max. 80 Zeichen. */
  public static String clean(String s) {
    if (s == null) return "";
    String t = Normalizer.normalize(s, Normalizer.Form.NFC);
    t = t.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|#%]", " ").trim();
    t = t.replaceAll(" +", " ");
    t = t.replaceAll("^[. ]+|[. ]+$", "");
    if (t.length() > MAX_NAME) t = t.substring(0, MAX_NAME).trim();
    return t;
  }
}
