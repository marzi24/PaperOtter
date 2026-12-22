package de.papernest.drive;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONObject;

/**
 * Verzeichnis aller Dokumente im Archiv, gebildet aus den Metadaten-Dateien
 * (.papernest/Metadaten/&lt;UUID&gt;.json) – also auch Dokumente vom Partner-Handy oder aus der
 * NAS-Version, wenn deren Metadaten im selben Archiv liegen. Reines Java (testbar).
 */
public final class ArchiveIndex {

  private ArchiveIndex() {}

  /** Bekannte Schluessel; alles andere sind Zusatzfelder des Dokumenttyps. */
  private static final Set<String> KNOWN =
      new TreeSet<>(
          java.util.Arrays.asList(
              "id", "created", "profileId", "typeId", "categoryId", "folder", "file",
              "createdLevel", "currentLevel", "version", "date", "sender", "subject", "amount",
              "course", "reference", "manual", "type", "category", "profile", "source", "quality",
              "pages", "saved", "driveFileId", "driveFolderId", "due", "state", "tax", "text"));

  public static final class Entry {
    public String metaFileId = "";
    public String id = "";
    public String date = "";
    public String sender = "";
    public String subject = "";
    public String profile = "";
    public String profileId = "";
    public String category = "";
    public String categoryId = "";
    public String type = "";
    public String typeId = "";
    public String amount = "";
    public String course = "";
    public String reference = "";
    public String folder = "";
    public String file = "";
    public String driveFileId = "";
    public String driveFolderId = "";
    public String saved = "";
    public int pages;
    /** Frist (yyyy-MM-dd), Stand ("offen", "bezahlt", "erledigt"), steuerrelevant. */
    public String due = "";
    public String state = "";
    public boolean tax;
    public String invoiceNo = "";
    /** Zusatzfelder als "Name: Wert" je Zeile. */
    public String extras = "";
    /** Kleingeschriebener Suchtext (ohne Akzente). */
    String haystack = "";

    public String year() {
      return date.length() >= 4 ? date.substring(0, 4) : "";
    }

    /** Anzeige-Datum TT.MM.JJJJ. */
    public String displayDate() {
      if (date.length() >= 10) {
        return date.substring(8, 10) + "." + date.substring(5, 7) + "." + date.substring(0, 4);
      }
      return date;
    }

    public String title() {
      if (!subject.isEmpty()) return subject;
      if (!type.isEmpty()) return type;
      return file.replaceFirst("(?i)\\.pdf$", "");
    }
  }

  /** Liest eine Metadaten-Datei; null, wenn sie unbrauchbar ist. */
  public static Entry parse(String metaFileId, String json) {
    JSONObject o;
    try {
      o = new JSONObject(json);
    } catch (Exception e) {
      return null;
    }
    Entry e = new Entry();
    e.metaFileId = metaFileId;
    e.id = o.optString("id");
    e.date = o.optString("date");
    e.sender = o.optString("sender");
    e.subject = o.optString("subject");
    e.profile = o.optString("profile");
    e.profileId = o.optString("profileId");
    e.category = o.optString("category");
    e.categoryId = o.optString("categoryId");
    e.type = o.optString("type");
    e.typeId = o.optString("typeId");
    e.amount = o.optString("amount");
    e.course = o.optString("course");
    e.reference = o.optString("reference");
    e.folder = o.optString("folder");
    e.file = o.optString("file");
    e.driveFileId = o.optString("driveFileId");
    e.driveFolderId = o.optString("driveFolderId");
    e.saved = o.optString("saved");
    e.pages = o.optInt("pages", 0);
    e.due = o.optString("due");
    e.state = o.optString("state");
    e.tax = o.optBoolean("tax");
    e.invoiceNo = o.optString("Rechnungsnummer");
    StringBuilder ex = new StringBuilder();
    for (Iterator<String> it = o.keys(); it.hasNext(); ) {
      String k = it.next();
      if (KNOWN.contains(k)) continue;
      Object v = o.opt(k);
      if (v == null || v instanceof JSONObject || String.valueOf(v).isEmpty()) continue;
      if (ex.length() > 0) ex.append('\n');
      ex.append(k).append(": ").append(v);
    }
    e.extras = ex.toString();
    if (e.id.isEmpty() && e.file.isEmpty()) return null;
    e.haystack =
        norm(
            String.join(
                " ",
                e.date,
                e.displayDate(),
                e.sender,
                e.subject,
                e.profile,
                e.category,
                e.type,
                e.amount,
                e.course,
                e.reference,
                e.folder,
                e.file,
                e.extras,
                e.state,
                o.optString("text")));
    return e;
  }

  /** Kleinbuchstaben, ohne Akzente; ae/oe/ue/ss gelten wie ä/ö/ü/ß. */
  static String norm(String s) {
    String t = s.toLowerCase(Locale.GERMAN).replace("ß", "ss");
    t = t.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue");
    t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    return t;
  }

  /** Filter der Archiv-Ansicht; leere Werte = alle. */
  public static final class Filter {
    public String text = "";
    public String profile = "";
    public String category = "";
    public String type = "";
    public String year = "";
    /** "", "offen" (inkl. ueberfaellig) oder "steuer". */
    public String status = "";
    /** Zusaetzlich erlaubte Treffer der Drive-Volltextsuche (Datei-IDs bzw. Dateinamen). */
    public Set<String> textHits;
  }

  public static boolean matches(Entry e, Filter f) {
    if (!f.profile.isEmpty() && !f.profile.equals(e.profile)) return false;
    if (!f.category.isEmpty() && !f.category.equals(e.category)) return false;
    if (!f.type.isEmpty() && !f.type.equals(e.type)) return false;
    if (!f.year.isEmpty() && !f.year.equals(e.year())) return false;
    if ("offen".equals(f.status) && !"offen".equals(e.state)) return false;
    if ("steuer".equals(f.status) && !e.tax) return false;
    String q = norm(f.text.trim());
    if (q.isEmpty()) return true;
    if (f.textHits != null
        && (f.textHits.contains(e.driveFileId) || f.textHits.contains("name:" + e.file))) {
      return true;
    }
    for (String word : q.split("\\s+")) {
      if (!e.haystack.contains(word)) return false;
    }
    return true;
  }

  public static List<Entry> filter(Collection<Entry> all, Filter f) {
    List<Entry> out = new ArrayList<>();
    for (Entry e : all) {
      if (matches(e, f)) out.add(e);
    }
    out.sort(NEWEST_FIRST);
    return out;
  }

  public static final Comparator<Entry> NEWEST_FIRST =
      (a, b) -> {
        int c = b.date.compareTo(a.date);
        if (c != 0) return c;
        return b.saved.compareTo(a.saved);
      };

  /** Sortierte, eindeutige Werte (fuer die Auswahllisten). */
  public static List<String> values(Collection<Entry> all, String field) {
    TreeSet<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (Entry e : all) {
      String v;
      switch (field) {
        case "profile":
          v = e.profile;
          break;
        case "category":
          v = e.category;
          break;
        case "type":
          v = e.type;
          break;
        default:
          v = e.year();
      }
      if (!v.isEmpty()) set.add(v);
    }
    List<String> l = new ArrayList<>(set);
    if ("year".equals(field)) java.util.Collections.reverse(l);
    return l;
  }

  /**
   * Liest einen Betrag wie "1.234,56 €", "12,5", "EUR 99.90" oder "-3,00". Gibt null zurueck,
   * wenn kein Betrag erkennbar ist.
   */
  public static BigDecimal parseAmount(String s) {
    if (s == null) return null;
    String t = s.replaceAll("[^0-9,.\\-]", "");
    if (t.isEmpty() || !t.matches(".*[0-9].*")) return null;
    boolean neg = t.startsWith("-");
    t = t.replace("-", "");
    int comma = t.lastIndexOf(',');
    int dot = t.lastIndexOf('.');
    String num;
    if (comma >= 0 && dot >= 0) {
      // das hintere Zeichen ist das Dezimaltrennzeichen
      num = comma > dot ? t.replace(".", "").replace(',', '.') : t.replace(",", "");
    } else if (comma >= 0) {
      num = t.indexOf(',') == comma && t.length() - comma - 1 <= 2
          ? t.replace(',', '.')
          : t.replace(",", "");
    } else if (dot >= 0) {
      // "1.234" (deutsch, Tausender) vs. "12.50"
      num = t.indexOf('.') == dot && t.length() - dot - 1 <= 2 ? t : t.replace(".", "");
    } else {
      num = t;
    }
    try {
      BigDecimal b = new BigDecimal(num);
      return neg ? b.negate() : b;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** Summe der Betraege und Anzahl der Dokumente mit Betrag. */
  public static final class Sum {
    public BigDecimal total = BigDecimal.ZERO;
    public int count;
  }

  public static Sum sum(Collection<Entry> list) {
    Sum s = new Sum();
    for (Entry e : list) {
      BigDecimal b = parseAmount(e.amount);
      if (b == null) continue;
      s.total = s.total.add(b);
      s.count++;
    }
    return s;
  }

  /** Betrag deutsch formatiert, z. B. "1.234,56 €". */
  public static String formatEuro(BigDecimal b) {
    java.text.NumberFormat f = java.text.NumberFormat.getNumberInstance(Locale.GERMANY);
    f.setMinimumFractionDigits(2);
    f.setMaximumFractionDigits(2);
    return f.format(b) + " €";
  }
}
