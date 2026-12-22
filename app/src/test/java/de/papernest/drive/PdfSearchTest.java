package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.RectF;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class PdfSearchTest {

  /** Seite wie vom Collector gebaut: Woerter mit je einem Rechteck pro Zeichen, dazwischen null. */
  private static PdfSearch.PageText page(String... words) {
    PdfSearch.PageText p = new PdfSearch.PageText();
    for (String w : words) {
      if (p.text.length() > 0) {
        p.text.append(' ');
        p.boxes.add(null);
      }
      for (int i = 0; i < w.length(); i++) {
        p.text.append(w.charAt(i));
        p.boxes.add(new RectF());
      }
    }
    return p;
  }

  @Test
  public void normalisieren() {
    assertEquals("kfz versicherung", PdfSearch.normalize("  Kfz \n  VERSICHERUNG "));
    assertEquals("", PdfSearch.normalize("   "));
    assertEquals("", PdfSearch.normalize(null));
  }

  @Test
  public void findenOhneGrossKlein() {
    List<PdfSearch.PageText> pages =
        new ArrayList<>(
            Arrays.asList(
                page("Kfz-Versicherung", "Beitragsrechnung", "2026"),
                page("Neue", "Beitragsrechnung", "und", "beitragsrechnung")));
    PdfSearch s = new PdfSearch(pages);
    assertTrue(s.hasText());
    List<PdfSearch.Hit> hits = s.find("BEITRAGSRECHNUNG");
    assertEquals(3, hits.size());
    assertEquals(0, hits.get(0).page);
    assertEquals(1, hits.get(1).page);
    assertEquals(1, hits.get(2).page);
    // ueber ein Leerzeichen hinweg
    assertEquals(1, s.find("versicherung  beitrags").size());
    assertEquals(0, s.find("Haftpflicht").size());
    assertEquals(0, s.find(" ").size());
  }

  @Test
  public void nurBild() {
    PdfSearch s = new PdfSearch(new ArrayList<>(Arrays.asList(new PdfSearch.PageText())));
    assertFalse(s.hasText());
    assertEquals(0, s.find("text").size());
  }
}
