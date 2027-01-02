package de.papernest.drive;

/**
 * Bildfilter fuer gescannte Seiten, auf ARGB-Pixeln (int[]) gerechnet – ohne Android, damit sie
 * sich testen lassen.
 *
 * <ul>
 *   <li>{@link #GRAY} Graustufen mit etwas mehr Kontrast (wie bisher)
 *   <li>{@link #BW} Schwarzweiss fuer Textdokumente: Papier wird weiss, Schrift schwarz
 *   <li>{@link #SHADOW} Schatten entfernen: Papierfarbe gleichmaessig weiss, Farben bleiben
 *   <li>{@link #VIVID} Farbe kraeftig: mehr Saettigung und Kontrast (Fotos, Stempel, Grafiken)
 * </ul>
 *
 * Grundidee bei BW und SHADOW: Die Papierfarbe wird stueckweise geschaetzt (hellster Bereich je
 * Kachel, geglaettet) und jedes Pixel durch sie geteilt. So verschwinden Schatten und Farbstiche.
 */
public final class ImageFilters {

  public static final int COLOR = 0;
  public static final int GRAY = 1;
  public static final int BW = 2;
  public static final int SHADOW = 3;
  public static final int VIVID = 4;

  private ImageFilters() {}

  /** Filter anwenden; veraendert {@code px} direkt. */
  public static void apply(int[] px, int w, int h, int mode) {
    switch (mode) {
      case GRAY:
        gray(px);
        break;
      case BW:
        bw(px, background(px, w, h));
        break;
      case SHADOW:
        shadow(px, background(px, w, h));
        break;
      case VIVID:
        vivid(px);
        break;
      default:
        // Farbe: unveraendert
    }
  }

  static int lum(int c) {
    int r = (c >> 16) & 0xFF;
    int g = (c >> 8) & 0xFF;
    int b = c & 0xFF;
    return (r * 77 + g * 151 + b * 28) >> 8;
  }

  private static int clamp(int v) {
    return v < 0 ? 0 : v > 255 ? 255 : v;
  }

  private static int rgb(int r, int g, int b) {
    return 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
  }

  /**
   * Papierfarbe je Pixel schaetzen: Seite in Kacheln teilen, je Kachel die Farbe der hellsten
   * Pixel (Mittel der oberen 10 %) nehmen, Ausreisser glaetten und weich auf volle Groesse ziehen.
   */
  static int[] background(int[] px, int w, int h) {
    int tile = Math.max(8, Math.min(w, h) / 40);
    int sw = (w + tile - 1) / tile;
    int sh = (h + tile - 1) / tile;
    int[] small = new int[sw * sh];
    int[] hist = new int[256];
    for (int ty = 0; ty < sh; ty++) {
      for (int tx = 0; tx < sw; tx++) {
        java.util.Arrays.fill(hist, 0);
        int x0 = tx * tile;
        int y0 = ty * tile;
        int x1 = Math.min(w, x0 + tile);
        int y1 = Math.min(h, y0 + tile);
        int n = 0;
        for (int y = y0; y < y1; y += 2) {
          for (int x = x0; x < x1; x += 2) {
            hist[lum(px[y * w + x])]++;
            n++;
          }
        }
        // Grenze fuer die hellsten 10 %
        int need = Math.max(1, n / 10);
        int limit = 255;
        for (int acc = 0; limit > 0; limit--) {
          acc += hist[limit];
          if (acc >= need) break;
        }
        long r = 0;
        long g = 0;
        long b = 0;
        int k = 0;
        for (int y = y0; y < y1; y += 2) {
          for (int x = x0; x < x1; x += 2) {
            int c = px[y * w + x];
            if (lum(c) >= limit) {
              r += (c >> 16) & 0xFF;
              g += (c >> 8) & 0xFF;
              b += c & 0xFF;
              k++;
            }
          }
        }
        small[ty * sw + tx] = k == 0 ? 0xFFFFFFFF : rgb((int) (r / k), (int) (g / k), (int) (b / k));
      }
    }
    // Kacheln voller Schrift (z. B. Ueberschrift) sind dunkler als ihr Umfeld: hellsten Nachbarn
    // nehmen (3x3), dann glaetten (3x3-Mittel)
    small = neighbourhood(small, sw, sh, true);
    small = neighbourhood(small, sw, sh, false);
    return upscale(small, sw, sh, w, h, tile);
  }

  /** 3x3-Nachbarschaft: hellster Wert (max) oder Mittelwert je Kanal. */
  private static int[] neighbourhood(int[] s, int sw, int sh, boolean max) {
    int[] out = new int[s.length];
    for (int y = 0; y < sh; y++) {
      for (int x = 0; x < sw; x++) {
        int br = -1;
        int best = s[y * sw + x];
        int r = 0;
        int g = 0;
        int b = 0;
        int n = 0;
        for (int dy = -1; dy <= 1; dy++) {
          int yy = y + dy;
          if (yy < 0 || yy >= sh) continue;
          for (int dx = -1; dx <= 1; dx++) {
            int xx = x + dx;
            if (xx < 0 || xx >= sw) continue;
            int c = s[yy * sw + xx];
            if (max) {
              int l = lum(c);
              if (l > br) {
                br = l;
                best = c;
              }
            } else {
              r += (c >> 16) & 0xFF;
              g += (c >> 8) & 0xFF;
              b += c & 0xFF;
              n++;
            }
          }
        }
        out[y * sw + x] = max ? best : rgb(r / n, g / n, b / n);
      }
    }
    return out;
  }

  /** Kachelwerte bilinear auf volle Groesse ziehen (Kachelmitte = Stuetzstelle). */
  private static int[] upscale(int[] s, int sw, int sh, int w, int h, int tile) {
    int[] out = new int[w * h];
    for (int y = 0; y < h; y++) {
      float fy = Math.max(0f, Math.min(sh - 1f, (y + 0.5f) / tile - 0.5f));
      int y0 = (int) fy;
      int y1 = Math.min(sh - 1, y0 + 1);
      float wy = fy - y0;
      for (int x = 0; x < w; x++) {
        float fx = Math.max(0f, Math.min(sw - 1f, (x + 0.5f) / tile - 0.5f));
        int x0 = (int) fx;
        int x1 = Math.min(sw - 1, x0 + 1);
        float wx = fx - x0;
        int a = s[y0 * sw + x0];
        int b = s[y0 * sw + x1];
        int c = s[y1 * sw + x0];
        int d = s[y1 * sw + x1];
        out[y * w + x] =
            rgb(
                bil((a >> 16) & 0xFF, (b >> 16) & 0xFF, (c >> 16) & 0xFF, (d >> 16) & 0xFF, wx, wy),
                bil((a >> 8) & 0xFF, (b >> 8) & 0xFF, (c >> 8) & 0xFF, (d >> 8) & 0xFF, wx, wy),
                bil(a & 0xFF, b & 0xFF, c & 0xFF, d & 0xFF, wx, wy));
      }
    }
    return out;
  }

  private static int bil(int a, int b, int c, int d, float wx, float wy) {
    float top = a + (b - a) * wx;
    float bot = c + (d - c) * wx;
    return Math.round(top + (bot - top) * wy);
  }

  /** Graustufen mit Kontrast 1,15 (wie bisher). */
  static void gray(int[] px) {
    for (int i = 0; i < px.length; i++) {
      int l = Math.round((lum(px[i]) - 127.5f) * 1.15f + 127.5f);
      px[i] = rgb(l, l, l);
    }
  }

  /** Schwarzweiss: Helligkeit relativ zum Papier, weiche Schwelle (glatte Buchstabenkanten). */
  static void bw(int[] px, int[] bg) {
    final int lo = 140;
    final int hi = 205;
    for (int i = 0; i < px.length; i++) {
      int b = Math.max(1, lum(bg[i]));
      int n = lum(px[i]) * 255 / b;
      int v = n <= lo ? 0 : n >= hi ? 255 : (n - lo) * 255 / (hi - lo);
      px[i] = rgb(v, v, v);
    }
  }

  /** Schatten entfernen: jeden Kanal durch die Papierfarbe teilen, dann leicht Kontrast. */
  static void shadow(int[] px, int[] bg) {
    for (int i = 0; i < px.length; i++) {
      int c = px[i];
      int p = bg[i];
      int r = ((c >> 16) & 0xFF) * 255 / Math.max(1, (p >> 16) & 0xFF);
      int g = ((c >> 8) & 0xFF) * 255 / Math.max(1, (p >> 8) & 0xFF);
      int b = (c & 0xFF) * 255 / Math.max(1, p & 0xFF);
      px[i] = rgb((r - 15) * 255 / 240, (g - 15) * 255 / 240, (b - 15) * 255 / 240);
    }
  }

  /**
   * Nur fuer die Texterkennung (das gespeicherte Bild bleibt, wie es ist): Graustufen, Schatten und
   * Papierfarbe herausgerechnet, blasse Schrift kraeftig. Ohne das fehlen im Schatten ganze Spalten,
   * und verblichene Kassenbons liefern fast nichts.
   */
  public static void forOcr(int[] px, int w, int h) {
    int[] bg = background(px, w, h);
    int[] hist = new int[256];
    for (int i = 0; i < px.length; i++) {
      int v = Math.min(255, lum(px[i]) * 255 / Math.max(1, lum(bg[i])));
      hist[v]++;
      px[i] = v;
    }
    // Schwarz = dunkelste 1,5 %, Weiss = knapp unter der Papierhelligkeit
    int dark = percentile(hist, px.length, 0.015);
    int paper = percentile(hist, px.length, 0.6);
    int lo = Math.min(dark, 215);
    int hi = Math.max(lo + 30, paper - 4);
    for (int i = 0; i < px.length; i++) {
      int v = clamp((px[i] - lo) * 255 / (hi - lo));
      px[i] = rgb(v, v, v);
    }
  }

  private static int percentile(int[] hist, int total, double part) {
    long need = Math.round(total * part);
    long sum = 0;
    for (int i = 0; i < 256; i++) {
      sum += hist[i];
      if (sum >= need) return i;
    }
    return 255;
  }

  /** Mehr Saettigung (1,4) und etwas Kontrast (1,1). */
  static void vivid(int[] px) {
    for (int i = 0; i < px.length; i++) {
      int c = px[i];
      int r = (c >> 16) & 0xFF;
      int g = (c >> 8) & 0xFF;
      int b = c & 0xFF;
      int l = lum(c);
      r = Math.round(l + (r - l) * 1.4f);
      g = Math.round(l + (g - l) * 1.4f);
      b = Math.round(l + (b - l) * 1.4f);
      px[i] =
          rgb(
              Math.round((r - 127.5f) * 1.1f + 127.5f),
              Math.round((g - 127.5f) * 1.1f + 127.5f),
              Math.round((b - 127.5f) * 1.1f + 127.5f));
    }
  }

  /**
   * Seite als 1-Bit-Bild packen (fuer Schwarzweiss-PDFs, ca. 10-mal kleiner als JPEG): je Zeile
   * ganze Bytes, hoechstes Bit zuerst, 1 = weiss, 0 = schwarz (wie DeviceGray mit 1 Bit).
   */
  public static byte[] packBits(int[] px, int w, int h, int threshold) {
    int rowBytes = (w + 7) / 8;
    byte[] out = new byte[rowBytes * h];
    for (int y = 0; y < h; y++) {
      int base = y * rowBytes;
      for (int x = 0; x < w; x++) {
        if (lum(px[y * w + x]) >= threshold) out[base + (x >> 3)] |= (byte) (0x80 >> (x & 7));
      }
    }
    return out;
  }
}
