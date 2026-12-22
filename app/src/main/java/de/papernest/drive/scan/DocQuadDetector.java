/*
 * Based on DocQuadDetector from MakeACopy, Copyright 2026 Christian Kierdorf,
 * licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 *
 * Modified for PaperOtter: reduced to the single-pass detection used by the camera
 * and crop screens; uses the NCNN based DocQuadRunner.
 */
package de.papernest.drive.scan;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Findet die vier Ecken eines Dokuments in einem Foto (TL, TR, BR, BL in Bildpixeln). */
public final class DocQuadDetector {

  /** Ergebnis einer Erkennung. */
  public static final class Quad {
    public final double[][] corners; // TL, TR, BR, BL
    public final double confidence; // 0..1

    Quad(double[][] corners, double confidence) {
      this.corners = corners;
      this.confidence = confidence;
    }
  }

  private static final DocQuadPostprocessor.PeakMode PEAK_MODE =
      DocQuadPostprocessor.PeakMode.REFINE_5X5_QUADRATIC;

  /** Schwarzer Rand beim Einpassen, genau wie im Training. */
  private static final int LETTERBOX_PAD_COLOR = 0xFF000000;

  private final DocQuadRunner runner;

  public DocQuadDetector(Context context) throws Exception {
    this.runner = DocQuadRunner.getInstance(context);
  }

  /** Erkennt das Dokument. Gibt {@code null} zurueck, wenn nichts Brauchbares gefunden wurde. */
  public Quad detect(Bitmap src) {
    Bitmap in256 = null;
    try {
      int srcW = src.getWidth();
      int srcH = src.getHeight();
      if (srcW <= 0 || srcH <= 0) return null;
      DocQuadLetterbox lb =
          DocQuadLetterbox.create(srcW, srcH, DocQuadRunner.IN_W, DocQuadRunner.IN_H);
      in256 = renderLetterbox256(src, lb);
      float[] input = bitmapToNchwFloat01(in256);
      DocQuadRunner.Outputs outputs = runner.run(input);
      DocQuadPostprocessor.Result r = DocQuadPostprocessor.postprocess(outputs, lb, PEAK_MODE);
      if (r == null || r.chosenQuadOriginal() == null || r.chosenQuadOriginal().length != 4) {
        return null;
      }
      if (!isValidQuad(r.chosenQuadOriginal(), srcW, srcH)) return null;
      return new Quad(r.chosenQuadOriginal(), r.cornerConfidence());
    } catch (Throwable t) {
      return null;
    } finally {
      if (in256 != null && !in256.isRecycled()) in256.recycle();
    }
  }

  /** Erkennung plus Feinjustierung der Ecken an den echten Papierkanten (fuer das fertige Foto). */
  public Quad detectAndRefine(Bitmap src) {
    Quad q = detect(src);
    if (q == null) return null;
    double[][] refined = EdgeSnapCornerRefiner.refine(src, q.corners);
    return new Quad(refined, q.confidence);
  }

  /** Vorverarbeitung wie im Training: RGB, 0..1, NCHW float32. */
  private static float[] bitmapToNchwFloat01(Bitmap bmp) {
    int w = bmp.getWidth();
    int h = bmp.getHeight();
    int hw = h * w;
    float[] out = new float[3 * hw];
    int[] px = new int[hw];
    bmp.getPixels(px, 0, w, 0, 0, w, h);
    for (int i = 0; i < hw; i++) {
      int c = px[i];
      out[i] = ((c >> 16) & 0xFF) / 255.0f;
      out[hw + i] = ((c >> 8) & 0xFF) / 255.0f;
      out[2 * hw + i] = (c & 0xFF) / 255.0f;
    }
    return out;
  }

  private static Bitmap renderLetterbox256(Bitmap src, DocQuadLetterbox lb) {
    Bitmap out =
        Bitmap.createBitmap(DocQuadRunner.IN_W, DocQuadRunner.IN_H, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(out);
    canvas.drawColor(LETTERBOX_PAD_COLOR);
    float left = (float) lb.offsetX;
    float top = (float) lb.offsetY;
    float right = (float) (lb.offsetX + (double) lb.srcW * lb.scale);
    float bottom = (float) (lb.offsetY + (double) lb.srcH * lb.scale);
    Paint paint = new Paint();
    paint.setFilterBitmap(true);
    paint.setDither(true);
    paint.setAntiAlias(true);
    canvas.drawBitmap(src, null, new RectF(left, top, right, bottom), paint);
    return out;
  }

  private static boolean isFinite(double v) {
    return !Double.isNaN(v) && !Double.isInfinite(v);
  }

  static boolean isValidQuad(double[][] c, int w, int h) {
    if (c == null || c.length != 4) return false;
    for (int i = 0; i < 4; i++) {
      if (c[i] == null || c[i].length != 2) return false;
      double x = c[i][0];
      double y = c[i][1];
      if (!isFinite(x) || !isFinite(y)) return false;
      if (x < -w * 0.25 || x > w * 1.25) return false;
      if (y < -h * 0.25 || y > h * 1.25) return false;
    }
    return isConvexTLTRBRBL(c);
  }

  /** Vier Ecken bilden ein konvexes Viereck in der Reihenfolge TL, TR, BR, BL. */
  static boolean isConvexTLTRBRBL(double[][] c) {
    double prevSign = 0.0;
    for (int i = 0; i < 4; i++) {
      double[] a = c[i];
      double[] b = c[(i + 1) % 4];
      double[] d = c[(i + 2) % 4];
      double cross = (b[0] - a[0]) * (d[1] - b[1]) - (b[1] - a[1]) * (d[0] - b[0]);
      if (!isFinite(cross) || cross == 0.0) return false;
      double sign = Math.signum(cross);
      if (i == 0) {
        if (sign < 0.0) return false;
        prevSign = sign;
      } else if (sign != prevSign) {
        return false;
      }
    }
    return true;
  }
}
