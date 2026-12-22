package de.papernest.drive;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/**
 * Zeigt das Foto mit den vier erkannten Ecken. Die Ecken lassen sich mit dem Finger verschieben;
 * dabei zeigt eine Lupe den Bereich unter dem Finger vergroessert.
 */
public class CropView extends View {

  private Bitmap bitmap;
  private double[][] quad; // Bildkoordinaten TL, TR, BR, BL
  private int active = -1;
  private float touchX;
  private float touchY;

  private final Matrix toView = new Matrix();
  private float scale = 1f;
  private float offX;
  private float offY;

  private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final Paint shade = new Paint();
  private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint handleRing = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint loupeRing = new Paint(Paint.ANTI_ALIAS_FLAG);

  public CropView(Context c) {
    super(c);
    shade.setColor(0x99000000);
    line.setColor(0xFF3DDC84);
    line.setStrokeWidth(Ui.dp(c, 2.5f));
    line.setStyle(Paint.Style.STROKE);
    handle.setColor(0x553DDC84);
    handleRing.setColor(0xFF3DDC84);
    handleRing.setStyle(Paint.Style.STROKE);
    handleRing.setStrokeWidth(Ui.dp(c, 3));
    loupeRing.setColor(Color.WHITE);
    loupeRing.setStyle(Paint.Style.STROKE);
    loupeRing.setStrokeWidth(Ui.dp(c, 3));
    setBackgroundColor(0xFF111111);
  }

  public void setImage(Bitmap bmp, double[][] corners) {
    this.bitmap = bmp;
    this.quad = new double[4][2];
    for (int i = 0; i < 4; i++) {
      quad[i][0] = corners[i][0];
      quad[i][1] = corners[i][1];
    }
    requestLayout();
    invalidate();
  }

  public double[][] getQuad() {
    return quad;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (bitmap == null || quad == null) return;
    computeTransform();
    canvas.drawBitmap(bitmap, toView, bmpPaint);

    // Bereich ausserhalb der Ecken abdunkeln
    Path outside = new Path();
    outside.setFillType(Path.FillType.EVEN_ODD);
    outside.addRect(
        offX, offY, offX + bitmap.getWidth() * scale, offY + bitmap.getHeight() * scale,
        Path.Direction.CW);
    Path poly = polygonPath();
    outside.addPath(poly);
    canvas.drawPath(outside, shade);
    canvas.drawPath(poly, line);

    float r = Ui.dp(getContext(), 16);
    for (int i = 0; i < 4; i++) {
      float x = vx(quad[i][0]);
      float y = vy(quad[i][1]);
      canvas.drawCircle(x, y, r, handle);
      canvas.drawCircle(x, y, r, handleRing);
    }
    if (active >= 0) drawLoupe(canvas);
  }

  private void drawLoupe(Canvas canvas) {
    float radius = Ui.dp(getContext(), 60);
    float margin = Ui.dp(getContext(), 16);
    // Lupe auf der Seite gegenueber dem Finger
    float cx = touchX < getWidth() / 2f ? getWidth() - radius - margin : radius + margin;
    float cy = radius + margin;
    double ix = quad[active][0];
    double iy = quad[active][1];
    float zoom = scale * 2.5f;
    Matrix m = new Matrix();
    m.postScale(zoom, zoom);
    m.postTranslate((float) (cx - ix * zoom), (float) (cy - iy * zoom));
    canvas.save();
    Path clip = new Path();
    clip.addCircle(cx, cy, radius, Path.Direction.CW);
    canvas.clipPath(clip);
    canvas.drawColor(0xFF111111);
    canvas.drawBitmap(bitmap, m, bmpPaint);
    // Kanten auch in der Lupe zeigen
    Path p = new Path();
    for (int i = 0; i < 4; i++) {
      float x = (float) (quad[i][0] * zoom) + (float) (cx - ix * zoom);
      float y = (float) (quad[i][1] * zoom) + (float) (cy - iy * zoom);
      if (i == 0) p.moveTo(x, y);
      else p.lineTo(x, y);
    }
    p.close();
    canvas.drawPath(p, line);
    canvas.restore();
    canvas.drawCircle(cx, cy, radius, loupeRing);
    canvas.drawLine(cx - 12, cy, cx + 12, cy, loupeRing);
    canvas.drawLine(cx, cy - 12, cx, cy + 12, loupeRing);
  }

  private Path polygonPath() {
    Path p = new Path();
    for (int i = 0; i < 4; i++) {
      float x = vx(quad[i][0]);
      float y = vy(quad[i][1]);
      if (i == 0) p.moveTo(x, y);
      else p.lineTo(x, y);
    }
    p.close();
    return p;
  }

  private void computeTransform() {
    float pad = Ui.dp(getContext(), 24);
    float availW = getWidth() - 2 * pad;
    float availH = getHeight() - 2 * pad;
    scale = Math.min(availW / bitmap.getWidth(), availH / bitmap.getHeight());
    offX = (getWidth() - bitmap.getWidth() * scale) / 2f;
    offY = (getHeight() - bitmap.getHeight() * scale) / 2f;
    toView.reset();
    toView.postScale(scale, scale);
    toView.postTranslate(offX, offY);
  }

  private float vx(double x) {
    return (float) (offX + x * scale);
  }

  private float vy(double y) {
    return (float) (offY + y * scale);
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (bitmap == null || quad == null) return false;
    touchX = e.getX();
    touchY = e.getY();
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        active = nearestCorner(touchX, touchY);
        if (active >= 0) getParent().requestDisallowInterceptTouchEvent(true);
        invalidate();
        return active >= 0;
      case MotionEvent.ACTION_MOVE:
        if (active >= 0) {
          double ix = (touchX - offX) / scale;
          double iy = (touchY - offY) / scale;
          quad[active][0] = clamp(ix, 0, bitmap.getWidth() - 1);
          quad[active][1] = clamp(iy, 0, bitmap.getHeight() - 1);
          invalidate();
        }
        return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        active = -1;
        invalidate();
        return true;
      default:
        return false;
    }
  }

  private int nearestCorner(float x, float y) {
    float max = Ui.dp(getContext(), 48);
    int best = -1;
    float bestD = Float.MAX_VALUE;
    for (int i = 0; i < 4; i++) {
      float d = (float) Math.hypot(vx(quad[i][0]) - x, vy(quad[i][1]) - y);
      if (d < bestD) {
        bestD = d;
        best = i;
      }
    }
    return bestD <= max ? best : -1;
  }

  private static double clamp(double v, double lo, double hi) {
    return Math.max(lo, Math.min(hi, v));
  }

  /** Prueft, ob die Ecken ein brauchbares (konvexes) Viereck bilden. */
  public boolean isQuadValid() {
    if (quad == null) return false;
    double sign = 0;
    for (int i = 0; i < 4; i++) {
      double[] a = quad[i];
      double[] b = quad[(i + 1) % 4];
      double[] c = quad[(i + 2) % 4];
      double cross = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0]);
      if (cross == 0) return false;
      if (sign == 0) sign = Math.signum(cross);
      else if (Math.signum(cross) != sign) return false;
    }
    return true;
  }
}
