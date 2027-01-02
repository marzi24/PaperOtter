package de.papernest.drive;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Texterkennung direkt auf dem Handy mit Tesseract (Open Source, Apache 2.0).
 * Sprachen: Deutsch und Englisch. Zwei Stufen (Einstellung "Texterkennung"):
 *
 * <ul>
 *   <li>Schnell: tessdata_fast (assets/tessdata)
 *   <li>Genau: tessdata_best (assets/tessdata_best) – erkennt schlechte Scans und kleine Schrift
 *       besser, braucht aber etwa doppelt so lange
 * </ul>
 *
 * Fuer die schnelle Probe der automatischen Drehung wird immer die schnelle Stufe genutzt.
 */
public final class Ocr {

  /** Ein erkanntes Wort mit Position im Seitenbild. */
  public static final class Word {
    public final String text;
    public final Rect box;

    Word(String text, Rect box) {
      this.text = text;
      this.box = box;
    }
  }

  /** Ergebnis fuer eine Seite. */
  public static final class PageText {
    public final int width;
    public final int height;
    public final List<Word> words = new ArrayList<>();
    public String fullText = "";
    /** Mittlere Sicherheit der Erkennung (0..100). */
    public int meanConf;

    public PageText(int width, int height) {
      this.width = width;
      this.height = height;
    }
  }

  private static final String LANGUAGES = "deu+eng";
  private static final String[] LANGUAGE_FILES = {"deu.traineddata", "eng.traineddata"};

  /** Woerter mit geringerer Sicherheit (0..100) kommen nicht in die Textebene. */
  private static final float MIN_WORD_CONFIDENCE = 20f;

  private static TessBaseAPI fastTess;
  private static TessBaseAPI bestTess;

  private Ocr() {}

  /** Sind die genauen Sprachdaten in dieser App enthalten? */
  public static boolean bestAvailable(Context ctx) {
    try (InputStream in = ctx.getAssets().open("tessdata_best/" + LANGUAGE_FILES[0])) {
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  /** Engine fuer die eingestellte Stufe (faellt auf "schnell" zurueck, wenn "genau" fehlt). */
  private static TessBaseAPI engine(Context ctx) throws Exception {
    if (new Settings(ctx).ocrAccurate() && bestAvailable(ctx)) {
      if (bestTess == null) bestTess = start(ctx, "tessdata_best", "tesseract-best");
      return bestTess;
    }
    return fastEngine(ctx);
  }

  private static TessBaseAPI fastEngine(Context ctx) throws Exception {
    if (fastTess == null) fastTess = start(ctx, "tessdata", "tesseract");
    return fastTess;
  }

  /** Tesseract starten. Die Sprachdateien werden dafuer einmal aus der App kopiert. */
  private static TessBaseAPI start(Context ctx, String assetDir, String folder) throws Exception {
    File base = new File(ctx.getFilesDir(), folder);
    File dir = new File(base, "tessdata");
    if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("tessdata nicht anlegbar");
    for (String name : LANGUAGE_FILES) {
      copyAssetIfNeeded(ctx, assetDir + "/" + name, new File(dir, name));
    }
    TessBaseAPI api = new TessBaseAPI();
    if (!api.init(base.getAbsolutePath(), LANGUAGES, TessBaseAPI.OEM_LSTM_ONLY)) {
      api.recycle();
      throw new IllegalStateException("Tesseract konnte nicht gestartet werden");
    }
    api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
    return api;
  }

  /** Nicht mehr benoetigte Engine freigeben (z. B. nach Umstellen auf "schnell"). */
  public static synchronized void releaseUnused(Context ctx) {
    if (!new Settings(ctx).ocrAccurate() && bestTess != null) {
      bestTess.recycle();
      bestTess = null;
    }
  }

  private static void copyAssetIfNeeded(Context ctx, String asset, File target) throws Exception {
    long assetSize;
    try (android.content.res.AssetFileDescriptor fd = ctx.getAssets().openFd(asset)) {
      assetSize = fd.getLength(); // klappt nur bei unkomprimierten Assets (siehe build.gradle)
    } catch (Exception e) {
      try (InputStream in = ctx.getAssets().open(asset)) {
        assetSize = in.available();
      }
    }
    if (target.exists() && target.length() == assetSize && assetSize > 0) return;
    File tmp = new File(target.getAbsolutePath() + ".tmp");
    try (InputStream in = ctx.getAssets().open(asset);
        OutputStream out = new FileOutputStream(tmp)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
    if (!tmp.renameTo(target)) throw new IllegalStateException("Sprachdatei nicht kopierbar");
  }

  /**
   * Schnelle Probe: Wie viele Buchstaben stehen in sicher gelesenen Woertern? Fuer die automatische
   * Drehung werden damit die vier Ausrichtungen verglichen. Die mittlere Sicherheit allein taugt
   * dafuer nicht: Bei blasser Schrift ist sie auch in der falschen Richtung manchmal hoch.
   */
  public static synchronized int quickLetters(Context ctx, Bitmap small) throws Exception {
    TessBaseAPI api = fastEngine(ctx.getApplicationContext());
    Bitmap clear = Pages.forOcr(small);
    try {
      api.setImage(clear);
      api.getUTF8Text(); // startet die Erkennung
      int letters = 0;
      ResultIterator it = api.getResultIterator();
      if (it != null) {
        try {
          it.begin();
          do {
            String w = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD);
            if (w == null || it.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD) < 70) continue;
            int n = w.replaceAll("[^\\p{L}]", "").length();
            if (n >= 3) letters += n;
          } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD));
        } finally {
          it.delete();
        }
      }
      return letters;
    } finally {
      api.clear();
      if (clear != small) clear.recycle();
    }
  }

  /** Erkennt den Text einer Seite. Nicht im UI-Thread aufrufen (dauert einige Sekunden). */
  public static synchronized PageText recognize(Context ctx, Bitmap page) throws Exception {
    TessBaseAPI api = engine(ctx.getApplicationContext());
    PageText pt = new PageText(page.getWidth(), page.getHeight());
    // Schatten und Papierfarbe herausrechnen, blasse Schrift kraeftiger: nur fuer das Lesen
    Bitmap clear = Pages.forOcr(page);
    api.setImage(clear);
    String text = api.getUTF8Text(); // startet die Erkennung
    pt.fullText = text == null ? "" : text;
    pt.meanConf = api.meanConfidence();

    ResultIterator it = api.getResultIterator();
    if (it != null) {
      try {
        it.begin();
        do {
          String w = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD);
          if (w == null || w.trim().isEmpty()) continue;
          if (it.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD) < MIN_WORD_CONFIDENCE) continue;
          Rect box = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD);
          if (box != null && box.width() > 0 && box.height() > 0) {
            pt.words.add(new Word(w.trim(), box));
          }
        } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD));
      } finally {
        it.delete();
      }
    }
    api.clear(); // Bild freigeben
    if (clear != page) clear.recycle();
    return pt;
  }
}
