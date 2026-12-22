package de.papernest.drive;

import android.graphics.RectF;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/**
 * Suche im Text eines PDFs. Bei PaperOtter-Scans ist das die unsichtbare Textebene aus der
 * Texterkennung. Liefert zu jedem Treffer die Seite und die Rechtecke in Seitenpunkten (Ursprung
 * oben links), damit der Viewer sie markieren kann.
 */
final class PdfSearch {

  /** Ein Treffer: Seite (ab 0) und ein Rechteck je Zeile. */
  static final class Hit {
    final int page;
    final List<RectF> boxes = new ArrayList<>();

    Hit(int page) {
      this.page = page;
    }
  }

  /** Text einer Seite mit einem Rechteck je Zeichen (null bei Leerzeichen). */
  static final class PageText {
    final StringBuilder text = new StringBuilder();
    final List<RectF> boxes = new ArrayList<>();
  }

  private final List<PageText> pages;

  PdfSearch(List<PageText> pages) {
    this.pages = pages;
  }

  /** Text aus dem PDF lesen (dauert etwas, nicht im UI-Thread aufrufen). */
  static PdfSearch load(File f) throws IOException {
    try (PDDocument doc = PDDocument.load(f)) {
      List<PageText> out = new ArrayList<>();
      for (int i = 0; i < doc.getNumberOfPages(); i++) out.add(new PageText());
      Collector c = new Collector(out);
      c.setSortByPosition(true);
      c.writeText(doc, new NullWriter());
      return new PdfSearch(out);
    }
  }

  /** Hat das PDF ueberhaupt Text (sonst ist es nur ein Bild)? */
  boolean hasText() {
    for (PageText p : pages) {
      for (int i = 0; i < p.text.length(); i++) {
        if (!Character.isWhitespace(p.text.charAt(i))) return true;
      }
    }
    return false;
  }

  /** Alle Treffer, Gross-/Kleinschreibung egal. */
  List<Hit> find(String query) {
    List<Hit> hits = new ArrayList<>();
    String q = normalize(query);
    if (q.isEmpty()) return hits;
    for (int pi = 0; pi < pages.size(); pi++) {
      PageText p = pages.get(pi);
      String t = lower(p.text);
      int from = 0;
      while (from <= t.length() - q.length()) {
        int at = t.indexOf(q, from);
        if (at < 0) break;
        Hit h = new Hit(pi);
        RectF line = null;
        for (int k = at; k < at + q.length(); k++) {
          RectF b = p.boxes.get(k);
          if (b == null) continue;
          if (line != null && Math.abs(b.centerY() - line.centerY()) < Math.max(1f, line.height() * 0.6f)) {
            line.union(b);
          } else {
            line = new RectF(b);
            h.boxes.add(line);
          }
        }
        if (!h.boxes.isEmpty()) hits.add(h);
        from = at + q.length();
      }
    }
    return hits;
  }

  /** Kleinbuchstaben, Leerraum zu einem Leerzeichen; Laenge pro Zeichen bleibt gleich. */
  static String normalize(String s) {
    if (s == null) return "";
    StringBuilder sb = new StringBuilder();
    boolean space = false;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (Character.isWhitespace(ch)) {
        space = sb.length() > 0;
      } else {
        if (space) sb.append(' ');
        space = false;
        sb.append(Character.toLowerCase(ch));
      }
    }
    return sb.toString();
  }

  private static String lower(CharSequence s) {
    char[] c = new char[s.length()];
    for (int i = 0; i < c.length; i++) c[i] = Character.toLowerCase(s.charAt(i));
    return new String(c);
  }

  /** Sammelt Zeichen mit Position je Seite. */
  private static final class Collector extends PDFTextStripper {
    private final List<PageText> pages;

    Collector(List<PageText> pages) throws IOException {
      super();
      this.pages = pages;
    }

    private PageText current() {
      int i = getCurrentPageNo() - 1;
      return i >= 0 && i < pages.size() ? pages.get(i) : null;
    }

    @Override
    protected void writeString(String text, List<TextPosition> positions) {
      PageText p = current();
      if (p == null) return;
      for (TextPosition tp : positions) {
        String u = tp.getUnicode();
        if (u == null || u.isEmpty()) continue;
        float x = tp.getXDirAdj();
        float y = tp.getYDirAdj();
        float w = tp.getWidthDirAdj();
        float h = tp.getHeightDir();
        if (h <= 0) h = tp.getFontSizeInPt();
        if (h <= 0) h = 10;
        RectF r = new RectF(x, y - h, x + Math.max(w, 1f), y);
        for (int k = 0; k < u.length(); k++) {
          char ch = u.charAt(k);
          if (Character.isWhitespace(ch)) {
            separator(p);
          } else {
            p.text.append(ch);
            p.boxes.add(r);
          }
        }
      }
    }

    @Override
    protected void writeWordSeparator() {
      PageText p = current();
      if (p != null) separator(p);
    }

    @Override
    protected void writeLineSeparator() {
      PageText p = current();
      if (p != null) separator(p);
    }

    private static void separator(PageText p) {
      int n = p.text.length();
      if (n > 0 && p.text.charAt(n - 1) != ' ') {
        p.text.append(' ');
        p.boxes.add(null);
      }
    }
  }

  /** Schreibt nichts; der Text wird oben im Collector gesammelt. */
  private static final class NullWriter extends Writer {
    @Override
    public void write(char[] cbuf, int off, int len) {}

    @Override
    public void flush() {}

    @Override
    public void close() {}
  }
}
