package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/** Unsichere Felder, Vorschlaege aus dem Text und der automatische Ausloeser. */
public class BedienungTest {

  private static final LocalDate TODAY = LocalDate.of(2027, 1, 2);

  private static Classifier.Result read(String text) {
    return Classifier.analyze(text, TODAY, new String[] {"Alex"});
  }

  // ------------------------------------------------------------------ Unsichere Felder

  @Test
  public void ohneTextIstAllesUnsicher() {
    Map<String, String> d = Doubts.find(read(""), "", false, "", false, false);
    assertTrue(d.containsKey(Doubts.FOLDER));
    assertTrue(d.containsKey(Doubts.DATE));
    assertTrue(d.containsKey(Doubts.SENDER));
    assertTrue(d.containsKey(Doubts.SUBJECT));
  }

  @Test
  public void eindeutigeRechnungOhneMarkierung() {
    Classifier.Result r =
        read("Stadtwerke Musterstadt GmbH\nRechnung\nDatum: 12.11.2026\nIhr Vertrag vom 03.05.2026\nStromrechnung 2026\nRechnungsbetrag 82,40 €\n");
    assertEquals(LocalDate.of(2026, 11, 12), r.date);
    assertTrue(r.dateSure);
    assertTrue(Doubts.find(r, "Stadtwerke", true, "Strom 2026", true, true).isEmpty());
  }

  @Test
  public void mehrereDatenOhneBeschriftung() {
    Classifier.Result r = read("Musterverein\nTreffen 03.11.2026 und 10.12.2026 im Vereinsheim\n");
    assertFalse(r.dateSure);
    assertTrue(Doubts.find(r, "Musterverein", true, "Treffen", true, true).containsKey(Doubts.DATE));
  }

  @Test
  public void zeugnisBrauchtKeinenAbsender() {
    assertFalse(Doubts.find(read("Zeugnis\n01.02.2019\n"), "", false, "Zeugnis Klassenstufe 2", true, true).containsKey(Doubts.SENDER));
  }

  // ------------------------------------------------------------------ Vorschlaege aus dem Text

  @Test
  public void zeilenPassendZumFeld() {
    String t =
        "Musterfirma Technik GmbH\nMusterstraße 5\n12345 Musterstadt\nHerrn\nAlex Muster\nKundennummer: 4711-0815\n"
            + "Auftragsbestätigung Regal\nSehr geehrter Herr Muster,\nwir haben Ihre Bestellung erhalten.\n"
            + "Zwischensumme 99,00 €\nGesamtbetrag 117,81 €\nIBAN DE00 1234 5678 9012 3456 00\n";
    List<String> from = LinePicks.sender(t);
    assertEquals("Musterfirma Technik GmbH", from.get(0));
    assertFalse(from.contains("Alex Muster"));
    assertTrue(LinePicks.subject(t).contains("Auftragsbestätigung Regal"));
    assertEquals("117,81 €", LinePicks.amount(t).get(0));
    assertTrue(LinePicks.reference(t).contains("4711-0815"));
    assertFalse(LinePicks.reference(t).toString().contains("DE00"));
    assertTrue(LinePicks.sender("").isEmpty());
  }

  // ------------------------------------------------------------------ Automatisch ausloesen

  private static final int W = 480;
  private static final int H = 640;
  private static final double[][] SHEET = {{60, 80}, {420, 82}, {422, 590}, {58, 588}};

  /** Vorschau mit Blatt; seed bestimmt, was darauf steht. */
  private static int[] page(int seed) {
    int[] g = new int[SteadyTrigger.W * SteadyTrigger.H];
    java.util.Random r = new java.util.Random(seed);
    for (int y = 0; y < SteadyTrigger.H; y++) {
      for (int x = 0; x < SteadyTrigger.W; x++) {
        boolean sheet = x > 5 && x < 42 && y > 7 && y < 58;
        g[y * SteadyTrigger.W + x] = !sheet ? 20 : r.nextInt(5) == 0 ? 150 : 230;
      }
    }
    return g;
  }

  private static int[] shifted(int[] g, int by) {
    int[] o = g.clone();
    for (int i = 0; i < o.length; i++) o[i] += by;
    return o;
  }

  /** Ein Bild alle 250 ms; gibt zurueck, wie oft ausgeloest wurde. */
  private static int run(SteadyTrigger t, double[][] quad, int[] image, int frames, long[] clock) {
    int fired = 0;
    for (int i = 0; i < frames; i++) {
      clock[0] += 250;
      if (t.feed(quad, W, H, image, clock[0]) == SteadyTrigger.State.FIRE) {
        fired++;
        t.captured();
      }
    }
    return fired;
  }

  @Test
  public void jedesBlattGenauEinmal() {
    SteadyTrigger t = new SteadyTrigger();
    long[] clock = {1000};
    int[] empty = new int[SteadyTrigger.W * SteadyTrigger.H];
    assertEquals(0, run(t, null, empty, 10, clock));
    assertEquals(1, run(t, SHEET, page(1), 40, clock));
    // Es wird etwas heller: immer noch dasselbe Blatt
    assertEquals(0, run(t, SHEET, shifted(page(1), 18), 20, clock));
    assertEquals(0, run(t, null, empty, 4, clock));
    assertEquals(1, run(t, SHEET, page(2), 40, clock));
    // Zweites, gleich aussehendes Formular nach einem Wechsel
    assertEquals(0, run(t, null, empty, 4, clock));
    assertEquals(1, run(t, SHEET, page(2), 40, clock));
  }

  @Test
  public void wechselWaehrendDesZuschnitts() {
    SteadyTrigger t = new SteadyTrigger();
    long[] clock = {1000};
    assertEquals(1, run(t, SHEET, page(1), 20, clock));
    int[] dark = new int[SteadyTrigger.W * SteadyTrigger.H];
    // Kamera startet kurz dunkel: kein Wechsel
    t.watch(dark);
    assertEquals(0, run(t, SHEET, page(1), 20, clock));
    for (int i = 0; i < 4; i++) t.watch(dark);
    assertEquals(1, run(t, SHEET, page(1), 20, clock));
  }

  @Test
  public void nichtBeiBewegung() {
    SteadyTrigger t = new SteadyTrigger();
    long clock = 0;
    for (int i = 0; i < 40; i++) {
      double d = (i % 2) * 20;
      double[][] q = {{60 + d, 80}, {420 + d, 82}, {422 + d, 590}, {58 + d, 588}};
      assertFalse(t.feed(q, W, H, page(1), clock += 250) == SteadyTrigger.State.FIRE);
    }
    // Hand arbeitet im Bild, Ecken bleiben stehen
    for (int i = 0; i < 40; i++) {
      assertFalse(t.feed(SHEET, W, H, page(i), clock += 250) == SteadyTrigger.State.FIRE);
    }
    double[][] card = {{200, 200}, {260, 200}, {260, 300}, {200, 300}};
    assertEquals(0, run(t, card, page(1), 20, new long[] {clock}));
  }

  @Test
  public void zuschnittNurOhneNachfrageWennEsEinBlattIst() {
    assertTrue(SteadyTrigger.looksLikeSheet(SHEET, W, H));
    // Ecke unten rechts auf der Ecke der Unterlage gelandet
    assertFalse(SteadyTrigger.looksLikeSheet(new double[][] {{60, 80}, {420, 82}, {478, 638}, {58, 588}}, W, H));
    assertFalse(SteadyTrigger.looksLikeSheet(null, W, H));
  }
}
