package de.papernest.drive;

/**
 * Loest am Staender von selbst aus: Erst wenn ein Blatt erkannt ist und Blatt und Bild eine gute
 * Sekunde ruhig liegen. Nach jeder Aufnahme wartet der Ausloeser, bis ein anderes Blatt da liegt,
 * sonst wuerde dieselbe Seite immer wieder aufgenommen.
 *
 * <p>Arbeitet auf einem sehr kleinen Graubild der Vorschau ({@link #W} x {@link #H}).
 */
public final class SteadyTrigger {

  public static final int W = 48;
  public static final int H = 64;

  public enum State {
    /** kein Blatt, oder es bewegt sich etwas */
    SEARCH,
    /** Blatt liegt ruhig, gleich wird ausgeloest */
    HOLD,
    /** dieses Blatt ist schon aufgenommen */
    DONE,
    /** jetzt ausloesen */
    FIRE
  }

  /** So lange muss alles ruhig liegen. */
  static final long HOLD_MS = 1200;
  /** Ecken duerfen sich so weit bewegen (Anteil der Bilddiagonale). */
  private static final double CORNER_DRIFT = 0.015;
  /** Ab diesem Helligkeitsunterschied (0..255) zaehlt ein Feld als anders. */
  private static final int CELL_DIFF = 14;
  private static final double STILL = 0.03;
  private static final double SAME_PAGE = 0.04;
  /** So viel Bild aendert sich nur, wenn ein Blatt weggenommen oder aufgelegt wird. */
  private static final double SWAPPED = 0.30;
  /** Kleinere Flaechen sind kein Blatt, das man scannen will. */
  private static final double MIN_AREA = 0.15;

  private int[] last;
  private int[] taken;
  private double[][] anchor;
  private long since;
  private boolean swapped;
  private int otherFrames;
  /** So viele Bilder hintereinander. Kurzes Dunkelwerden beim Kamerastart ist kein Blattwechsel. */
  private static final int SWAP_FRAMES = 3;

  /** Nach jeder Aufnahme (auch von Hand): Dieses Blatt nicht noch einmal. */
  public synchronized void captured() {
    taken = last;
    swapped = false;
    otherFrames = 0;
    anchor = null;
  }

  /** Waehrend der Zuschnitt zu sehen ist: nur mitbekommen, ob schon gewechselt wurde. */
  public synchronized void watch(int[] image) {
    if (taken != null) noticeSwap(changed(taken, image));
    last = image;
    anchor = null;
  }

  private void noticeSwap(double other) {
    otherFrames = other > SWAPPED ? otherFrames + 1 : 0;
    if (otherFrames >= SWAP_FRAMES) swapped = true;
  }

  public synchronized State feed(double[][] quad, int w, int h, int[] image, long now) {
    double moved = last == null ? 1 : changed(last, image);
    last = image;
    double other = taken == null ? 1 : changed(taken, image);
    noticeSwap(other);
    if (quad == null || area(quad) < MIN_AREA * w * h) {
      anchor = null;
      return State.SEARCH;
    }
    if (!swapped && other < SAME_PAGE) {
      anchor = null;
      return State.DONE;
    }
    if (anchor == null || moved > STILL || drift(anchor, quad) > CORNER_DRIFT * Math.hypot(w, h)) {
      anchor = quad;
      since = now;
      return State.SEARCH;
    }
    if (now - since < HOLD_MS) return State.HOLD;
    anchor = null;
    return State.FIRE;
  }

  /** Anteil der Felder, die sich deutlich unterscheiden. Gleichmaessig heller/dunkler zaehlt nicht. */
  static double changed(int[] a, int[] b) {
    if (a == null || b == null || a.length != b.length) return 1;
    // Mittlere Verschiebung ueber den Median: ein Blattwechsel verschiebt ihn nicht ins Leere
    int[] diff = new int[a.length];
    for (int i = 0; i < a.length; i++) diff[i] = b[i] - a[i];
    int[] sorted = diff.clone();
    java.util.Arrays.sort(sorted);
    int shift = Math.max(-25, Math.min(25, sorted[sorted.length / 2]));
    int n = 0;
    for (int d : diff) if (Math.abs(d - shift) > CELL_DIFF) n++;
    return n / (double) a.length;
  }

  private static double drift(double[][] a, double[][] b) {
    double max = 0;
    for (int i = 0; i < 4; i++) max = Math.max(max, Math.hypot(a[i][0] - b[i][0], a[i][1] - b[i][1]));
    return max;
  }

  static double area(double[][] q) {
    double s = 0;
    for (int i = 0; i < 4; i++) {
      double[] a = q[i];
      double[] b = q[(i + 1) % 4];
      s += a[0] * b[1] - b[0] * a[1];
    }
    return Math.abs(s) / 2;
  }

  /**
   * Sieht das Viereck nach einem Blatt von oben aus? Gegenueberliegende Seiten etwa gleich lang,
   * Ecken ungefaehr rechtwinklig. Nur dann darf der Zuschnitt ohne Nachfrage uebernommen werden.
   */
  public static boolean looksLikeSheet(double[][] q, int w, int h) {
    if (q == null || q.length != 4 || area(q) < MIN_AREA * w * h) return false;
    double[] len = new double[4];
    for (int i = 0; i < 4; i++) {
      double[] a = q[i];
      double[] b = q[(i + 1) % 4];
      len[i] = Math.hypot(b[0] - a[0], b[1] - a[1]);
      if (len[i] < 1) return false;
    }
    if (ratio(len[0], len[2]) < 0.9 || ratio(len[1], len[3]) < 0.9) return false;
    for (int i = 0; i < 4; i++) {
      double[] p = q[(i + 3) % 4];
      double[] c = q[i];
      double[] n = q[(i + 1) % 4];
      double cos =
          ((p[0] - c[0]) * (n[0] - c[0]) + (p[1] - c[1]) * (n[1] - c[1])) / (len[(i + 3) % 4] * len[i]);
      if (Math.abs(cos) > 0.14) return false; // mehr als 8 Grad daneben
    }
    return true;
  }

  private static double ratio(double a, double b) {
    return Math.min(a, b) / Math.max(a, b);
  }
}
