package de.papernest.drive;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.net.Uri;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Bildfunktionen: laden, entzerren, drehen, Graustufen, speichern. */
public final class Pages {

  private Pages() {}

  /** Laedt ein Bild verkleinert (laengste Seite hoechstens maxSide) und richtet es nach EXIF aus. */
  public static Bitmap decodeScaled(Context ctx, Uri uri, int maxSide) throws Exception {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
      BitmapFactory.decodeStream(in, null, bounds);
    }
    int longSide = Math.max(bounds.outWidth, bounds.outHeight);
    if (longSide <= 0) throw new IllegalArgumentException("Bild kann nicht gelesen werden");
    int sample = 1;
    while (longSide / (sample * 2) >= maxSide) sample *= 2;
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inSampleSize = sample;
    Bitmap bmp;
    try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
      bmp = BitmapFactory.decodeStream(in, null, opts);
    }
    if (bmp == null) throw new IllegalArgumentException("Bild kann nicht gelesen werden");
    int rotation = 0;
    try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
      ExifInterface exif = new ExifInterface(in);
      rotation = exif.getRotationDegrees();
    } catch (Exception ignored) {
      // ohne EXIF
    }
    bmp = scaleDown(bmp, maxSide);
    if (rotation != 0) bmp = rotate(bmp, rotation);
    return bmp;
  }

  /** Verkleinert, falls die laengste Seite groesser als maxSide ist (gibt alte Bitmap frei). */
  public static Bitmap scaleDown(Bitmap src, int maxSide) {
    int longSide = Math.max(src.getWidth(), src.getHeight());
    if (longSide <= maxSide) return src;
    float s = maxSide / (float) longSide;
    Bitmap out =
        Bitmap.createScaledBitmap(
            src, Math.round(src.getWidth() * s), Math.round(src.getHeight() * s), true);
    if (out != src) src.recycle();
    return out;
  }

  public static Bitmap rotate(Bitmap src, int degrees) {
    if (degrees % 360 == 0) return src;
    Matrix m = new Matrix();
    m.postRotate(degrees);
    Bitmap out = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    if (out != src) src.recycle();
    return out;
  }

  /** Die vier Ecken des ganzen Bildes (TL, TR, BR, BL). */
  public static double[][] fullQuad(int w, int h) {
    return new double[][] {{0, 0}, {w - 1, 0}, {w - 1, h - 1}, {0, h - 1}};
  }

  /** Dreht Ecken um 90 Grad im Uhrzeigersinn passend zu rotate(bmp, 90). h = alte Bildhoehe. */
  public static double[][] rotateQuad90(double[][] q, int oldH) {
    double[][] r = new double[4][2];
    for (int i = 0; i < 4; i++) {
      r[i][0] = oldH - 1 - q[i][1];
      r[i][1] = q[i][0];
    }
    // Reihenfolge wieder auf TL, TR, BR, BL bringen
    return new double[][] {r[3], r[0], r[1], r[2]};
  }

  /** Entzerrt den Bereich innerhalb der vier Ecken zu einem geraden Rechteck. */
  public static Bitmap warp(Bitmap src, double[][] q, int maxSide) {
    double wTop = dist(q[0], q[1]);
    double wBottom = dist(q[3], q[2]);
    double hLeft = dist(q[0], q[3]);
    double hRight = dist(q[1], q[2]);
    double w = Math.max(wTop, wBottom);
    double h = Math.max(hLeft, hRight);
    double scale = Math.min(1.0, maxSide / Math.max(w, h));
    int outW = Math.max(1, (int) Math.round(w * scale));
    int outH = Math.max(1, (int) Math.round(h * scale));

    float[] srcPts = {
      (float) q[0][0], (float) q[0][1],
      (float) q[1][0], (float) q[1][1],
      (float) q[2][0], (float) q[2][1],
      (float) q[3][0], (float) q[3][1]
    };
    float[] dstPts = {0, 0, outW, 0, outW, outH, 0, outH};
    Matrix m = new Matrix();
    if (!m.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) {
      return Bitmap.createScaledBitmap(src, outW, outH, true);
    }
    Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    c.drawColor(0xFFFFFFFF);
    Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    c.drawBitmap(src, m, paint);
    return out;
  }

  /** Graustufen mit leicht erhoehtem Kontrast (bessere Lesbarkeit, kleinere Dateien). */
  public static Bitmap toGray(Bitmap src) {
    Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    ColorMatrix cm = new ColorMatrix();
    cm.setSaturation(0f);
    float contrast = 1.15f;
    float translate = (-0.5f * contrast + 0.5f) * 255f;
    ColorMatrix contrastM =
        new ColorMatrix(
            new float[] {
              contrast, 0, 0, 0, translate,
              0, contrast, 0, 0, translate,
              0, 0, contrast, 0, translate,
              0, 0, 0, 1, 0
            });
    cm.postConcat(contrastM);
    Paint p = new Paint();
    p.setColorFilter(new ColorMatrixColorFilter(cm));
    c.drawBitmap(src, 0, 0, p);
    src.recycle();
    return out;
  }

  /** Bildfilter anwenden (siehe {@link ImageFilters}); gibt ein neues Bild zurueck. */
  public static Bitmap applyFilter(Bitmap src, int mode) {
    if (mode == ImageFilters.COLOR) return src;
    int w = src.getWidth();
    int h = src.getHeight();
    int[] px = new int[w * h];
    src.getPixels(px, 0, w, 0, 0, w, h);
    ImageFilters.apply(px, w, h, mode);
    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    out.setPixels(px, 0, w, 0, 0, w, h);
    if (out != src) src.recycle();
    return out;
  }

  /** Aufbereitete Kopie fuer die Texterkennung; bei zu wenig Speicher das Original. */
  public static Bitmap forOcr(Bitmap src) {
    try {
      int w = src.getWidth();
      int h = src.getHeight();
      int[] px = new int[w * h];
      src.getPixels(px, 0, w, 0, 0, w, h);
      ImageFilters.forOcr(px, w, h);
      Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
      out.setPixels(px, 0, w, 0, 0, w, h);
      return out;
    } catch (OutOfMemoryError e) {
      return src;
    }
  }

  public static void saveJpeg(Bitmap bmp, File f, int quality) throws Exception {
    try (FileOutputStream out = new FileOutputStream(f)) {
      bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
    }
  }

  /**
   * Anteil "Tinte" auf der Seite (0..1): dunkle Pixel deutlich unter der mittleren Helligkeit,
   * Raender ausgenommen. Leere Seiten liegen meist unter 0,003.
   */
  public static double inkRatio(Bitmap src) {
    int w = 300;
    int h = Math.max(1, Math.round(src.getHeight() * (w / (float) src.getWidth())));
    Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
    int[] px = new int[w * h];
    small.getPixels(px, 0, w, 0, 0, w, h);
    if (small != src) small.recycle();
    int mx = w * 4 / 100;
    int my = h * 4 / 100;
    long sum = 0;
    int n = 0;
    int[] luma = new int[px.length];
    for (int y = my; y < h - my; y++) {
      for (int x = mx; x < w - mx; x++) {
        int c = px[y * w + x];
        int l = (((c >> 16) & 0xFF) * 299 + ((c >> 8) & 0xFF) * 587 + (c & 0xFF) * 114) / 1000;
        luma[y * w + x] = l;
        sum += l;
        n++;
      }
    }
    if (n == 0) return 1;
    int mean = (int) (sum / n);
    int dark = 0;
    for (int y = my; y < h - my; y++) {
      for (int x = mx; x < w - mx; x++) {
        if (luma[y * w + x] < mean - 60) dark++;
      }
    }
    return dark / (double) n;
  }

  /** Kopie mit laengster Seite maxSide (Original bleibt erhalten). */
  public static Bitmap scaledCopy(Bitmap src, int maxSide) {
    int longSide = Math.max(src.getWidth(), src.getHeight());
    if (longSide <= maxSide) return src.copy(Bitmap.Config.ARGB_8888, false);
    float s = maxSide / (float) longSide;
    return Bitmap.createScaledBitmap(
        src, Math.round(src.getWidth() * s), Math.round(src.getHeight() * s), true);
  }

  /** Gedrehte Kopie (Original bleibt erhalten). */
  public static Bitmap rotatedCopy(Bitmap src, int degrees) {
    Matrix m = new Matrix();
    m.postRotate(degrees);
    return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
  }

  /** Kleines Vorschaubild aus einer JPEG-Datei. */
  public static Bitmap thumbnail(File f, int maxSide) {
    BitmapFactory.Options b = new BitmapFactory.Options();
    b.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getAbsolutePath(), b);
    int sample = 1;
    while (Math.max(b.outWidth, b.outHeight) / (sample * 2) >= maxSide) sample *= 2;
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inSampleSize = sample;
    return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
  }

  private static double dist(double[] a, double[] b) {
    return Math.hypot(a[0] - b[0], a[1] - b[1]);
  }
}
