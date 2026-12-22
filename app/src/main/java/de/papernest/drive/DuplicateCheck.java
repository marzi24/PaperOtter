package de.papernest.drive;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Erkennt, ob ein Dokument wahrscheinlich schon abgelegt ist (z. B. zweimal gescannt oder per
 * Post und per E-Mail gekommen). Reines Java, damit es testbar ist.
 *
 * <p>Gleich gilt ein Dokument, wenn
 *
 * <ul>
 *   <li>Rechnungsnummer und Absender gleich sind, oder
 *   <li>Datum und Betrag gleich sind und der Absender passt (oder fehlt), oder
 *   <li>Datum, Absender und Betreff gleich sind.
 * </ul>
 */
public final class DuplicateCheck {

  /** Die Angaben, die verglichen werden. */
  public static final class Doc {
    public String id = "";
    public String date = "";
    public String sender = "";
    public String subject = "";
    public String amount = "";
    public String invoiceNo = "";
    /** Fuer die Meldung: Titel und Ort. */
    public String title = "";
    public String where = "";

    static Doc of(DocRecord d) {
      Doc x = new Doc();
      x.id = d.id == null ? "" : d.id;
      x.date = d.date;
      x.sender = d.sender;
      x.subject = d.subject;
      x.amount = d.amount;
      x.invoiceNo = d.extras.getOrDefault("Rechnungsnummer", "");
      x.title = d.fileName;
      x.where = d.isUploaded() ? "abgelegt" : "auf diesem Handy";
      return x;
    }

    static Doc of(ArchiveIndex.Entry e) {
      Doc x = new Doc();
      x.id = e.id;
      x.date = e.date;
      x.sender = e.sender;
      x.subject = e.subject;
      x.amount = e.amount;
      x.invoiceNo = e.invoiceNo;
      x.title = e.file.isEmpty() ? e.title() : e.file;
      x.where = "im Archiv" + (e.folder.isEmpty() ? "" : " (" + e.folder + ")");
      return x;
    }
  }

  private DuplicateCheck() {}

  /** Alle wahrscheinlichen Doppel zu {@code d} (ohne {@code d} selbst). */
  public static List<Doc> find(Doc d, Collection<Doc> existing) {
    List<Doc> out = new ArrayList<>();
    List<String> seen = new ArrayList<>();
    for (Doc e : existing) {
      if (e.id.equals(d.id) && !d.id.isEmpty()) continue;
      if (!e.id.isEmpty() && seen.contains(e.id)) continue;
      if (same(d, e)) {
        out.add(e);
        if (!e.id.isEmpty()) seen.add(e.id);
      }
    }
    return out;
  }

  static boolean same(Doc a, Doc b) {
    String sa = key(a.sender);
    String sb = key(b.sender);
    boolean senderSame = !sa.isEmpty() && sa.equals(sb);
    boolean senderFits = sa.isEmpty() || sb.isEmpty() || senderSame || sa.contains(sb) || sb.contains(sa);

    String ia = key(a.invoiceNo);
    if (!ia.isEmpty() && ia.length() >= 4 && ia.equals(key(b.invoiceNo)) && senderFits) return true;

    if (a.date.isEmpty() || !a.date.equals(b.date)) return false;
    BigDecimal x = ArchiveIndex.parseAmount(a.amount);
    BigDecimal y = ArchiveIndex.parseAmount(b.amount);
    if (x != null && y != null && x.signum() != 0 && x.compareTo(y) == 0 && senderFits) return true;
    String ta = key(a.subject);
    return senderSame && !ta.isEmpty() && ta.equals(key(b.subject));
  }

  /** Vergleichsform: klein, ohne Umlaut-Unterschiede, nur Buchstaben und Ziffern. */
  static String key(String s) {
    if (s == null) return "";
    return ArchiveIndex.norm(s).replaceAll("[^a-z0-9]", "");
  }
}
