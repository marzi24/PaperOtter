package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ImageFiltersTest {

  /** Papier mit Schatten (rechts dunkler) und schwarzen "Buchstaben"-Strichen. */
  private static int[] page(int w, int h) {
    int[] px = new int[w * h];
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        float shade = 1f - 0.5f * x / w; // rechts nur noch halb so hell
        int paper = Math.round(235 * shade);
        boolean ink = (y % 20 < 3) && (x % 50 < 30);
        int v = ink ? Math.round(40 * shade) : paper;
        px[y * w + x] = 0xFF000000 | (v << 16) | (v << 8) | Math.round(v * 0.9f);
      }
    }
    return px;
  }

  @Test
  public void schwarzweissMachtPapierWeissUndSchriftSchwarz() {
    int w = 400;
    int h = 300;
    int[] px = page(w, h);
    ImageFilters.apply(px, w, h, ImageFilters.BW);
    // Papier rechts im Schatten
    assertEquals(255, ImageFilters.lum(px[5 * w + 390]));
    // Strich rechts im Schatten
    assertTrue(ImageFilters.lum(px[1 * w + 360]) < 30);
  }

  @Test
  public void schattenEntfernen() {
    int w = 400;
    int h = 300;
    int[] px = page(w, h);
    ImageFilters.apply(px, w, h, ImageFilters.SHADOW);
    int left = ImageFilters.lum(px[10 * w + 40]);
    int right = ImageFilters.lum(px[10 * w + 390]);
    assertTrue("links " + left + ", rechts " + right, Math.abs(left - right) < 15 && right > 230);
  }

  /** Blasser Kassenbon mit Schatten: danach ist das Papier weiss und die Schrift dunkel. */
  @Test
  public void blasseSchriftFuerDieTexterkennung() {
    int w = 400;
    int h = 300;
    int[] px = new int[w * h];
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        float shade = 1f - 0.4f * y / h;
        boolean ink = (y % 20 < 2) && (x % 50 < 25);
        int v = Math.round((ink ? 195 : 225) * shade); // kaum dunkler als das Papier
        px[y * w + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
      }
    }
    ImageFilters.forOcr(px, w, h);
    assertTrue(ImageFilters.lum(px[10 * w + 40]) > 230);
    assertTrue(ImageFilters.lum(px[290 * w + 40]) > 230);
    assertTrue(ImageFilters.lum(px[21 * w + 10]) < 110);
    assertTrue(ImageFilters.lum(px[281 * w + 10]) < 110);
  }

  @Test
  public void bitsPacken() {
    int[] px = {0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF000000};
    byte[] b = ImageFilters.packBits(px, 9, 1, 128);
    assertEquals(2, b.length);
    assertEquals((byte) 0xBF, b[0]); // 1011 1111
    assertEquals((byte) 0x00, b[1]);
  }
}
