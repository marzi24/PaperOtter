package de.papernest.drive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ordnerstruktur ins Ablage-Profil uebernehmen: aus dem Zielordner eingelesen (Drive/NAS) oder aus
 * einer Vorlage.
 */
public final class StructureImport {

  /** Ein Ordner mit Unterordnern. */
  public static final class Folder {
    public final String name;
    public final List<Folder> children = new ArrayList<>();
    /** Nur fuer Vorlagen: automatische Unterordner und Kurs. */
    public String sub = ArchiveConfig.SUB_NONE;

    public boolean course;

    public Folder(String name) {
      this.name = name;
    }

    public Folder add(String childName) {
      Folder f = new Folder(childName);
      children.add(f);
      return f;
    }

    public Folder add(String childName, String sub) {
      Folder f = add(childName);
      f.sub = sub;
      return f;
    }
  }

  private StructureImport() {}

  /** Ordner, die nie uebernommen werden (Konfiguration, Papierkorb usw.). */
  public static boolean skip(String name) {
    if (name == null) return true;
    String n = name.trim();
    return n.isEmpty() || n.startsWith(".") || n.startsWith("@") || n.startsWith("#")
        || n.equalsIgnoreCase("$RECYCLE.BIN");
  }

  /**
   * Fehlende Ordner ergaenzen. Vorhandene (gleicher Name am selben Ort) bleiben, wie sie sind.
   *
   * @return Anzahl neu angelegter Ordner
   */
  public static int merge(ArchiveConfig c, List<Folder> top) {
    int[] count = {0};
    for (Folder f : top) mergeInto(c, "", f, count);
    return count[0];
  }

  private static void mergeInto(ArchiveConfig c, String parentId, Folder f, int[] count) {
    if (skip(f.name)) return;
    String name = ArchiveConfig.clean(f.name);
    if (name.isEmpty()) return;
    ArchiveConfig.Item existing = null;
    for (ArchiveConfig.Item it : c.children(parentId)) {
      if (it.name.equalsIgnoreCase(name)) existing = it;
    }
    if (existing == null) {
      try {
        existing = c.addCategory(name, parentId);
        existing.sub = f.sub;
        existing.course = f.course;
        count[0]++;
      } catch (ArchiveConfig.InvalidException e) {
        return; // z. B. zu viele Ordner
      }
    }
    for (Folder child : f.children) mergeInto(c, existing.id, child, count);
  }

  /**
   * Ordner komplett durch die Struktur ersetzen. Ordner mit gleichem Pfad behalten ihre UUID, damit
   * schon abgelegte Dokumente ihre Zuordnung behalten.
   */
  public static void replace(ArchiveConfig c, List<Folder> top) {
    Map<String, ArchiveConfig.Item> old = new HashMap<>();
    for (ArchiveConfig.Node n : c.tree()) old.put(pathKey(c, n.item), n.item);
    c.categories.clear();
    for (Folder f : top) replaceInto(c, "", "", f, old);
    if (c.categories.isEmpty()) {
      c.categories.add(new ArchiveConfig.Item(ArchiveConfig.newId(), "00 Eingang", null));
    }
  }

  private static void replaceInto(
      ArchiveConfig c, String parentId, String parentKey, Folder f, Map<String, ArchiveConfig.Item> old) {
    if (skip(f.name)) return;
    String name = ArchiveConfig.clean(f.name);
    if (name.isEmpty()) return;
    for (ArchiveConfig.Item it : c.children(parentId)) if (it.name.equalsIgnoreCase(name)) return;
    if (c.categories.size() >= ArchiveConfig.MAX_CATEGORIES) return;
    String key = parentKey + "/" + name.toLowerCase(Locale.ROOT);
    ArchiveConfig.Item prev = old.get(key);
    ArchiveConfig.Item it =
        new ArchiveConfig.Item(prev != null ? prev.id : ArchiveConfig.newId(), name, null);
    it.parent = parentId;
    it.sub = f.sub;
    it.course = f.course;
    if (prev != null) {
      it.scheme = prev.scheme;
      if (ArchiveConfig.SUB_NONE.equals(f.sub)) it.sub = prev.sub;
      it.course = f.course || prev.course;
    }
    c.categories.add(it);
    for (Folder child : f.children) replaceInto(c, it.id, key, child, old);
  }

  private static String pathKey(ArchiveConfig c, ArchiveConfig.Item it) {
    StringBuilder sb = new StringBuilder();
    for (ArchiveConfig.Item p : c.chain(it)) sb.append('/').append(p.name.toLowerCase(Locale.ROOT));
    return sb.toString();
  }

  // ------------------------------------------------------------------ Vorlage

  /** Vorlage "Privathaushalt (nummeriert)". */
  public static List<Folder> householdTemplate() {
    List<Folder> t = new ArrayList<>();
    t.add(new Folder("00 Eingang"));
    Folder p = new Folder("01 Persönliches");
    p.add("Urkunden & Ausweise");
    p.add("Familie");
    t.add(p);
    Folder w = new Folder("02 Wohnen");
    w.add("Miete & Kauf");
    w.add("Nebenkosten", ArchiveConfig.SUB_YEAR);
    w.add("Handwerker & Geräte");
    t.add(w);
    Folder m = new Folder("03 Mobilität");
    m.add("Auto");
    m.add("Führerschein & Tickets");
    t.add(m);
    Folder f = new Folder("04 Finanzen");
    f.add("Banken & Depot", ArchiveConfig.SUB_YEAR);
    f.add("Kredite");
    f.add("Rente", ArchiveConfig.SUB_PROFILE);
    t.add(f);
    Folder v = new Folder("05 Versicherungen");
    v.add("Krankenversicherung");
    v.add("Kfz");
    v.add("Haftpflicht & Hausrat");
    v.add("Sonstige");
    t.add(v);
    Folder g = new Folder("06 Gesundheit");
    g.sub = ArchiveConfig.SUB_PROFILE;
    t.add(g);
    Folder a = new Folder("07 Arbeit");
    a.add("Lohnabrechnungen", ArchiveConfig.SUB_YEAR);
    a.add("Verträge & Zeugnisse");
    a.add("Bewerbungen");
    t.add(a);
    Folder b = new Folder("08 Bildung");
    b.course = true;
    t.add(b);
    Folder s = new Folder("09 Steuern & Behörden");
    s.add("Steuererklärung", ArchiveConfig.SUB_PROFILE_YEAR);
    s.add("Behörden");
    t.add(s);
    t.add(new Folder("10 Einkäufe & Garantien"));
    Folder fr = new Folder("11 Freizeit");
    fr.add("Urlaub");
    fr.add("Hobbys");
    t.add(fr);
    t.add(new Folder("12 Sonstiges"));
    return t;
  }

  /** Namensschema, das zur Vorlage passt. */
  public static final String TEMPLATE_SCHEME = "{datum} {typ} {absender} {betreff}";
}
