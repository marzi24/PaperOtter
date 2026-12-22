package de.papernest.drive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Zeichnet in der Kameravorschau den live erkannten Dokumentrahmen. */
public class QuadOverlayView extends View {

  private double[][] quad; // Koordinaten im Analysebild
  private int imgW;
  private int imgH;
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

  public QuadOverlayView(Context c) {
    super(c);
    fill.setColor(0x333DDC84);
    stroke.setColor(0xFF3DDC84);
    stroke.setStyle(Paint.Style.STROKE);
    stroke.setStrokeWidth(Ui.dp(c, 3));
    stroke.setStrokeJoin(Paint.Join.ROUND);
  }

  /** Neuen Rahmen setzen (null = nichts erkannt). Glaettet leicht gegen Zittern. */
  public void setQuad(double[][] q, int w, int h) {
    if (q == null) {
      quad = null;
    } else if (quad == null || w != imgW || h != imgH) {
      quad = copy(q);
    } else {
      for (int i = 0; i < 4; i++) {
        quad[i][0] = quad[i][0] * 0.5 + q[i][0] * 0.5;
        quad[i][1] = quad[i][1] * 0.5 + q[i][1] * 0.5;
      }
    }
    imgW = w;
    imgH = h;
    postInvalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (quad == null || imgW == 0 || imgH == 0) return;
    // Vorschau nutzt FIT_CENTER: Bild mittig eingepasst
    float s = Math.min(getWidth() / (float) imgW, getHeight() / (float) imgH);
    float ox = (getWidth() - imgW * s) / 2f;
    float oy = (getHeight() - imgH * s) / 2f;
    Path p = new Path();
    for (int i = 0; i < 4; i++) {
      float x = (float) (ox + quad[i][0] * s);
      float y = (float) (oy + quad[i][1] * s);
      if (i == 0) p.moveTo(x, y);
      else p.lineTo(x, y);
    }
    p.close();
    canvas.drawPath(p, fill);
    canvas.drawPath(p, stroke);
  }

  private static double[][] copy(double[][] q) {
    double[][] c = new double[4][2];
    for (int i = 0; i < 4; i++) {
      c[i][0] = q[i][0];
      c[i][1] = q[i][1];
    }
    return c;
  }
}
