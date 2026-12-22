package de.papernest.drive;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Eigener PDF-Viewer: alle Seiten untereinander, mit zwei Fingern zoomen, doppelt tippen,
 * wischen. Gezeichnet wird mit dem in Android eingebauten PdfRenderer, ohne fremde Bibliothek.
 *
 * <p>Jede Seite wird einmal in Bildschirmbreite gerendert (Zwischenspeicher). Beim Zoomen wird
 * nach kurzer Pause zusaetzlich der sichtbare Ausschnitt in voller Schaerfe gerendert.
 */
public class PdfPagesView extends View {

  /** Aktuelle Seite (ab 1) hat sich geaendert. */
  public interface Listener {
    void onPageChanged(int page, int count);
  }

  /** Ergebnis von {@link #open}: null = ok. */
  public interface OpenCallback {
    void done(Exception error);
  }

  private static final float MAX_ZOOM = 8f;
  private static final float DOUBLE_TAP_ZOOM = 2.5f;

  private final ExecutorService renderThread = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private final OverScroller scroller;
  private final ScaleGestureDetector scaleDetector;
  private final GestureDetector gestures;
  private final Paint pagePaint = new Paint();
  private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final Paint hitPaint = new Paint();
  private final Paint currentHitPaint = new Paint();
  private final RectF tmp = new RectF();
  private final float gap;
  private final float hitPad;

  // Nur im Render-Thread benutzen (PdfRenderer darf immer nur eine Seite offen haben)
  private PdfRenderer pdf;
  private ParcelFileDescriptor fd;

  private int count;
  private float[] pageW = new float[0]; // Seitengroesse in Punkten (1/72 Zoll)
  private float[] pageH = new float[0];
  // Anordnung bei Zoom 1, in Pixeln
  private float[] tops = new float[0];
  private float[] heights = new float[0];
  private float pageWidth1;
  private float contentH1;
  private int layoutWidth;

  private float zoom = 1f;
  private float sx, sy; // Scrollposition im gezoomten Inhalt
  private boolean scaling;
  private ValueAnimator zoomAnim;
  private boolean released;

  private final int cacheBytes;
  private final LruCache<Integer, Bitmap> base;
  private final Set<Integer> pending = new HashSet<>();
  private final Set<Integer> failed = new HashSet<>();
  private int baseStamp;
  private volatile int visFirst, visLast;

  private Bitmap sharp;
  private float sharpZoom = 1f, sharpX, sharpY;
  private volatile int sharpSeq;
  private int sharpShownSeq;
  private final Runnable sharpTask = this::renderSharp;

  private int lastPage = -1;
  private Listener listener;

  private List<PdfSearch.Hit> hits = new ArrayList<>();
  private int currentHit = -1;

  public PdfPagesView(Context c) {
    super(c);
    gap = Ui.dp(c, 8);
    hitPad = Ui.dp(c, 2);
    scroller = new OverScroller(c);
    pagePaint.setColor(Color.WHITE);
    hitPaint.setColor(0x66FFD54F);
    currentHitPaint.setColor(0x99FF9800);
    setBackgroundColor(Ui.dark(c) ? 0xFF1A1A1A : 0xFFD6D6D6);

    long maxMem = Runtime.getRuntime().maxMemory();
    cacheBytes = (int) Math.min(Integer.MAX_VALUE, Math.max(16L << 20, maxMem / 5));
    base =
        new LruCache<Integer, Bitmap>(cacheBytes) {
          @Override
          protected int sizeOf(Integer key, Bitmap b) {
            return b.getByteCount();
          }
        };

    scaleDetector =
        new ScaleGestureDetector(
            c,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              @Override
              public boolean onScaleBegin(ScaleGestureDetector d) {
                scaling = true;
                stopAnimations();
                return true;
              }

              @Override
              public boolean onScale(ScaleGestureDetector d) {
                zoomAround(zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
              }

              @Override
              public void onScaleEnd(ScaleGestureDetector d) {
                scaling = false;
                changed();
              }
            });

    gestures =
        new GestureDetector(
            c,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onDown(MotionEvent e) {
                stopAnimations();
                return true;
              }

              @Override
              public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                scrollTo(sx + dx, sy + dy);
                return true;
              }

              @Override
              public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (scaling) return true;
                scroller.fling(
                    Math.round(sx), Math.round(sy), Math.round(-vx), Math.round(-vy),
                    0, Math.round(maxX()), 0, Math.round(maxY()));
                postInvalidateOnAnimation();
                return true;
              }

              @Override
              public boolean onDoubleTap(MotionEvent e) {
                animateZoom(zoom < 1.5f ? DOUBLE_TAP_ZOOM : 1f, e.getX(), e.getY());
                return true;
              }
            });
  }

  public void setListener(Listener l) {
    listener = l;
  }

  public int pageCount() {
    return count;
  }

  /** PDF oeffnen. Der Callback kommt im UI-Thread. */
  public void open(File file, OpenCallback cb) {
    renderThread.execute(
        () -> {
          try {
            ParcelFileDescriptor p =
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer r;
            try {
              r = new PdfRenderer(p);
            } catch (Exception e) {
              p.close();
              throw e;
            }
            int n = r.getPageCount();
            float[] w = new float[n];
            float[] h = new float[n];
            for (int i = 0; i < n; i++) {
              try (PdfRenderer.Page pg = r.openPage(i)) {
                w[i] = Math.max(1, pg.getWidth());
                h[i] = Math.max(1, pg.getHeight());
              }
            }
            fd = p;
            pdf = r;
            main.post(
                () -> {
                  if (released) return;
                  count = n;
                  pageW = w;
                  pageH = h;
                  layoutPages();
                  invalidate();
                  notifyPage();
                  cb.done(n == 0 ? new IllegalStateException("Das PDF hat keine Seiten.") : null);
                });
          } catch (Exception e) {
            main.post(() -> cb.done(e));
          }
        });
  }

  /** Alles freigeben (in onDestroy aufrufen). */
  public void release() {
    if (released) return;
    released = true;
    main.removeCallbacksAndMessages(null);
    stopAnimations();
    renderThread.execute(
        () -> {
          try {
            if (pdf != null) pdf.close();
          } catch (Exception ignored) {
            // egal
          }
          try {
            if (fd != null) fd.close();
          } catch (Exception ignored) {
            // egal
          }
          pdf = null;
          fd = null;
        });
    renderThread.shutdown();
    base.evictAll();
    if (sharp != null) sharp.recycle();
    sharp = null;
  }

  // ------------------------------------------------------------------ Anordnung

  private void layoutPages() {
    int w = getWidth();
    if (w <= 0 || count == 0) return;
    layoutWidth = w;
    pageWidth1 = Math.max(1, w - 2 * gap);
    tops = new float[count];
    heights = new float[count];
    float y = gap;
    for (int i = 0; i < count; i++) {
      tops[i] = y;
      heights[i] = pageWidth1 * pageH[i] / pageW[i];
      y += heights[i] + gap;
    }
    contentH1 = y;
    clamp();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    if (count == 0) return;
    if (w != layoutWidth) {
      // Position (relativ zum Dokument) behalten, Zwischenspeicher neu aufbauen
      float rel = contentH1 > 0 ? (sy + oldh / 2f) / (contentH1 * zoom) : 0;
      layoutPages();
      baseStamp++;
      base.evictAll();
      pending.clear();
      failed.clear();
      dropSharp();
      sy = rel * contentH1 * zoom - h / 2f;
    }
    clamp();
    changed();
  }

  private float maxX() {
    return Math.max(0, layoutWidth * zoom - getWidth());
  }

  private float maxY() {
    return Math.max(0, contentH1 * zoom - getHeight());
  }

  private void clamp() {
    sx = Math.max(0, Math.min(sx, maxX()));
    sy = Math.max(0, Math.min(sy, maxY()));
  }

  // ------------------------------------------------------------------ Bewegen und Zoomen

  private void scrollTo(float x, float y) {
    sx = x;
    sy = y;
    clamp();
    changed();
  }

  private void zoomAround(float newZoom, float fx, float fy) {
    newZoom = Math.max(1f, Math.min(MAX_ZOOM, newZoom));
    float cx = (sx + fx) / zoom;
    float cy = (sy + fy) / zoom;
    zoom = newZoom;
    sx = cx * zoom - fx;
    sy = cy * zoom - fy;
    clamp();
    changed();
  }

  private void animateZoom(float target, float fx, float fy) {
    stopAnimations();
    zoomAnim = ValueAnimator.ofFloat(zoom, target);
    zoomAnim.setDuration(220);
    zoomAnim.addUpdateListener(a -> zoomAround((float) a.getAnimatedValue(), fx, fy));
    zoomAnim.start();
  }

  private void stopAnimations() {
    scroller.forceFinished(true);
    if (zoomAnim != null) zoomAnim.cancel();
  }

  @Override
  public boolean onTouchEvent(MotionEvent ev) {
    scaleDetector.onTouchEvent(ev);
    gestures.onTouchEvent(ev);
    int a = ev.getActionMasked();
    if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) changed();
    return true;
  }

  @Override
  public void computeScroll() {
    if (scroller.computeScrollOffset()) {
      sx = scroller.getCurrX();
      sy = scroller.getCurrY();
      clamp();
      changed();
      if (!scroller.isFinished()) postInvalidateOnAnimation();
    }
  }

  /** Nach jeder Bewegung: neu zeichnen, Seitenzahl melden, scharfen Ausschnitt vormerken. */
  private void changed() {
    invalidate();
    notifyPage();
    main.removeCallbacks(sharpTask);
    if (zoom > 1.01f) main.postDelayed(sharpTask, 200);
    else dropSharp();
  }

  private void notifyPage() {
    if (count == 0 || tops.length != count) return;
    float cy = (sy + getHeight() / 2f) / zoom;
    int p = 0;
    for (int i = 0; i < count; i++) if (tops[i] <= cy) p = i;
    if (p != lastPage) {
      lastPage = p;
      if (listener != null) listener.onPageChanged(p + 1, count);
    }
  }

  /** Zu einer Seite (ab 0) springen. */
  public void goToPage(int page) {
    if (count == 0 || tops.length != count) return;
    page = Math.max(0, Math.min(page, count - 1));
    stopAnimations();
    sy = (tops[page] - gap) * zoom;
    clamp();
    changed();
  }

  // ------------------------------------------------------------------ Zeichnen

  @Override
  protected void onDraw(Canvas c) {
    if (count == 0 || layoutWidth == 0 || tops.length != count) return;
    int vh = getHeight();
    int first = -1;
    int last = -1;
    for (int i = 0; i < count; i++) {
      float top = tops[i] * zoom - sy;
      float bottom = (tops[i] + heights[i]) * zoom - sy;
      if (bottom < 0 || top > vh) continue;
      if (first < 0) first = i;
      last = i;
      float left = gap * zoom - sx;
      tmp.set(left, top, left + pageWidth1 * zoom, bottom);
      c.drawRect(tmp, pagePaint);
      Bitmap b = base.get(i);
      if (b != null) c.drawBitmap(b, null, tmp, bitmapPaint);
      else requestBase(i);
    }
    if (first >= 0) {
      visFirst = first;
      visLast = last;
      requestBase(first - 1);
      requestBase(last + 1);
    }
    if (sharp != null && zoom > 1.01f) {
      // Scharfer Ausschnitt; nach kleinen Bewegungen passend verschoben/skaliert
      c.save();
      c.translate(-sx, -sy);
      float s = zoom / sharpZoom;
      c.scale(s, s);
      c.translate(sharpX, sharpY);
      c.drawBitmap(sharp, 0, 0, bitmapPaint);
      c.restore();
    }
    drawHits(c, first, last);
  }

  private void drawHits(Canvas c, int first, int last) {
    if (first < 0) return;
    for (int h = 0; h < hits.size(); h++) {
      PdfSearch.Hit hit = hits.get(h);
      if (hit.page < first || hit.page > last) continue;
      for (RectF box : hit.boxes) {
        screenRect(hit.page, box, tmp);
        tmp.inset(-hitPad, -hitPad);
        c.drawRect(tmp, h == currentHit ? currentHitPaint : hitPaint);
      }
    }
  }

  /** Rechteck in Seitenpunkten (Ursprung oben links) in Bildschirmpixel umrechnen. */
  private void screenRect(int page, RectF pts, RectF out) {
    float kx = pageWidth1 * zoom / pageW[page];
    float ky = heights[page] * zoom / pageH[page];
    float left = gap * zoom - sx;
    float top = tops[page] * zoom - sy;
    out.set(left + pts.left * kx, top + pts.top * ky, left + pts.right * kx, top + pts.bottom * ky);
  }

  private void requestBase(int i) {
    if (released || i < 0 || i >= count) return;
    if (pending.contains(i) || failed.contains(i) || base.get(i) != null) return;
    pending.add(i);
    int bw = Math.round(pageWidth1);
    int bh = Math.round(heights[i]);
    // Eine Seite darf hoechstens ein Fuenftel des Zwischenspeichers belegen
    long bytes = 4L * bw * bh;
    long limit = cacheBytes / 5;
    if (bytes > limit) {
      double f = Math.sqrt((double) limit / bytes);
      bw = (int) (bw * f);
      bh = (int) (bh * f);
    }
    final int w = Math.max(1, bw);
    final int h = Math.max(1, bh);
    final int stamp = baseStamp;
    renderThread.execute(
        () -> {
          Bitmap b = null;
          boolean skipped = false;
          if (pdf == null || i < visFirst - 2 || i > visLast + 2) {
            skipped = true; // inzwischen weit weg gescrollt
          } else {
            try {
              b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
              b.eraseColor(Color.WHITE);
              try (PdfRenderer.Page p = pdf.openPage(i)) {
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
              }
            } catch (Throwable t) {
              if (b != null) b.recycle();
              b = null;
            }
          }
          final Bitmap res = b;
          final boolean wasSkipped = skipped;
          main.post(
              () -> {
                if (released || stamp != baseStamp) return;
                pending.remove(i);
                if (res != null) {
                  base.put(i, res);
                  invalidate();
                } else if (!wasSkipped) {
                  failed.add(i);
                }
              });
        });
  }

  private void dropSharp() {
    main.removeCallbacks(sharpTask);
    sharpSeq++;
    if (sharp != null) {
      sharp.recycle();
      sharp = null;
    }
  }

  private void renderSharp() {
    if (released || count == 0 || getWidth() == 0 || zoom <= 1.01f) return;
    if (scaling || !scroller.isFinished() || (zoomAnim != null && zoomAnim.isRunning())) {
      main.postDelayed(sharpTask, 150);
      return;
    }
    final int vw = getWidth();
    final int vh = getHeight();
    final float z = zoom;
    final float x = sx;
    final float y = sy;
    final List<Integer> pages = new ArrayList<>();
    final List<RectF> rects = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      float top = tops[i] * zoom - sy;
      float bottom = (tops[i] + heights[i]) * zoom - sy;
      if (bottom < 0 || top > vh) continue;
      float left = gap * zoom - sx;
      pages.add(i);
      rects.add(new RectF(left, top, left + pageWidth1 * zoom, bottom));
    }
    if (pages.isEmpty()) return;
    final int seq = ++sharpSeq;
    renderThread.execute(
        () -> {
          if (seq != sharpSeq || pdf == null) return;
          Bitmap b = null;
          try {
            b = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            Paint white = new Paint();
            white.setColor(Color.WHITE);
            for (int k = 0; k < pages.size(); k++) {
              if (seq != sharpSeq) break;
              RectF r = rects.get(k);
              Rect clip =
                  new Rect(
                      Math.max(0, (int) Math.floor(r.left)),
                      Math.max(0, (int) Math.floor(r.top)),
                      Math.min(vw, (int) Math.ceil(r.right)),
                      Math.min(vh, (int) Math.ceil(r.bottom)));
              if (clip.isEmpty()) continue;
              cv.drawRect(clip, white);
              try (PdfRenderer.Page p = pdf.openPage(pages.get(k))) {
                Matrix m = new Matrix();
                m.setScale(r.width() / p.getWidth(), r.height() / p.getHeight());
                m.postTranslate(r.left, r.top);
                p.render(b, clip, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
              }
            }
          } catch (Throwable t) {
            if (b != null) b.recycle();
            return;
          }
          if (seq != sharpSeq) {
            b.recycle();
            return;
          }
          final Bitmap res = b;
          main.post(
              () -> {
                if (released || seq != sharpSeq || seq < sharpShownSeq) {
                  res.recycle();
                  return;
                }
                Bitmap old = sharp;
                sharp = res;
                sharpZoom = z;
                sharpX = x;
                sharpY = y;
                sharpShownSeq = seq;
                if (old != null) old.recycle();
                invalidate();
              });
        });
  }

  // ------------------------------------------------------------------ Suche

  public void setHits(List<PdfSearch.Hit> h) {
    hits = h != null ? h : new ArrayList<>();
    currentHit = -1;
    invalidate();
  }

  /** Treffer hervorheben und dorthin scrollen. */
  public void showHit(int index) {
    if (index < 0 || index >= hits.size() || tops.length != count) return;
    currentHit = index;
    PdfSearch.Hit hit = hits.get(index);
    if (hit.page >= count || hit.boxes.isEmpty()) {
      invalidate();
      return;
    }
    RectF box = hit.boxes.get(0);
    float x1 = gap + box.centerX() * pageWidth1 / pageW[hit.page];
    float y1 = tops[hit.page] + box.top * heights[hit.page] / pageH[hit.page];
    stopAnimations();
    sy = y1 * zoom - getHeight() / 3f;
    if (zoom > 1.01f) sx = x1 * zoom - getWidth() / 2f;
    clamp();
    changed();
  }
}
