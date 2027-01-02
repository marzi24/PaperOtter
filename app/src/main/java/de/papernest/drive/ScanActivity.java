package de.papernest.drive;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.common.util.concurrent.ListenableFuture;
import de.papernest.drive.scan.DocQuadDetector;
import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Scannen: Kameravorschau mit live erkanntem Dokumentrahmen (DocQuadNet-256 aus MakeACopy),
 * Aufnahme, danach Ecken pruefen/verschieben und entzerren. Mehrere Seiten nacheinander.
 *
 * <p>Wird auch fuer importierte Bilder benutzt (Extra {@link #EXTRA_IMPORT}): dann ohne Kamera,
 * jedes Bild geht direkt in den Zuschnitt.
 */
public class ScanActivity extends AppCompatActivity {

  public static final String EXTRA_IMPORT = "import_uris";
  /** Nur eine Seite aufnehmen und zurueckgeben (Seite im Pruefen-Bildschirm neu aufnehmen). */
  public static final String EXTRA_SINGLE = "single_page";
  public static final String RESULT_PAGE = "page";

  /** Groesste Bildseite, mit der Fotos verarbeitet werden (vor dem Entzerren). */
  private static final int WORK_MAX_SIDE = 4000;

  private final ExecutorService cameraExecutor = Executors.newSingleThreadExecutor();
  private final ExecutorService workExecutor = Executors.newSingleThreadExecutor();

  private FrameLayout root;
  private View cameraLayer;
  private View cropLayer;
  private PreviewView previewView;
  private QuadOverlayView overlay;
  private TextView cameraStatus;
  private MaterialButton doneButton;
  private MaterialButton shutter;
  private CropView cropView;
  private TextView cropHint;
  private MaterialButton filterButton;

  private ImageCapture imageCapture;
  private Camera camera;
  private DocQuadDetector detector;
  private volatile boolean analyzing = true;
  private long lastAnalysis;

  private Settings settings;
  private File sessionDir;
  private File docDir; // Ordner des aktuellen Dokuments (Stapel-Scan: je Dokument einer)
  private final ArrayList<ArrayList<String>> finishedDocs = new ArrayList<>();
  private boolean singleMode;
  private boolean handedOver;
  private MaterialButton nextDocButton;
  private final ArrayList<String> pages = new ArrayList<>();
  private final ArrayList<Uri> importQueue = new ArrayList<>();
  private boolean importMode;
  private Bitmap cropBitmap;
  private boolean busy;

  // Automatisch ausloesen (Staender)
  private final SteadyTrigger trigger = new SteadyTrigger();
  private MaterialButton autoButton;
  private MaterialButton applyButton;
  private View flash;
  /** Die aktuelle Aufnahme hat die App selbst ausgeloest. */
  private boolean autoShot;
  private final Handler handler = new Handler(Looper.getMainLooper());
  /** Zuschnitt wird von selbst uebernommen, wenn bis dahin niemand tippt. */
  private int countdown;
  private volatile long noticeUntil;
  private static final int COUNTDOWN_SECONDS = 3;

  private final ActivityResultLauncher<String> permissionLauncher =
      registerForActivityResult(
          new ActivityResultContracts.RequestPermission(),
          granted -> {
            if (granted) startCamera();
            else {
              Ui.toast(this, "Ohne Kamera-Erlaubnis kann nicht gescannt werden.");
              finish();
            }
          });

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (getSupportActionBar() != null) getSupportActionBar().hide();
    settings = new Settings(this);
    sessionDir = new File(getCacheDir(), "scan_" + System.currentTimeMillis());
    sessionDir.mkdirs();
    docDir = new File(sessionDir, "doc_1");
    docDir.mkdirs();
    singleMode = getIntent().getBooleanExtra(EXTRA_SINGLE, false);

    buildUi();

    workExecutor.execute(
        () -> {
          try {
            detector = new DocQuadDetector(this);
          } catch (Exception e) {
            AppLog.e(this, "Seitenmodell nicht verfügbar", e);
            runOnUiThread(
                () -> Ui.toast(this, "Seitenmodell nicht verfügbar. Einfacher Zuschnitt aktiv."));
          }
        });

    ArrayList<String> imports = getIntent().getStringArrayListExtra(EXTRA_IMPORT);
    if (imports != null && !imports.isEmpty()) {
      importMode = true;
      for (String s : imports) importQueue.add(Uri.parse(s));
      cameraLayer.setVisibility(View.GONE);
      nextImport();
    } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
        == PackageManager.PERMISSION_GRANTED) {
      startCamera();
    } else {
      permissionLauncher.launch(Manifest.permission.CAMERA);
    }

    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                onBack();
              }
            });
  }

  // ------------------------------------------------------------------ Oberflaeche

  private void buildUi() {
    root = new FrameLayout(this);
    root.setBackgroundColor(0xFF000000);

    // Kamera-Ebene
    FrameLayout cam = new FrameLayout(this);
    previewView = new PreviewView(this);
    previewView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
    cam.addView(previewView, new FrameLayout.LayoutParams(-1, -1));
    overlay = new QuadOverlayView(this);
    cam.addView(overlay, new FrameLayout.LayoutParams(-1, -1));

    cameraStatus = Ui.text(this, "Dokument wird gesucht…", 15);
    cameraStatus.setTextColor(0xFFFFFFFF);
    cameraStatus.setGravity(Gravity.CENTER);
    cameraStatus.setPadding(0, Ui.dp(this, 36), 0, Ui.dp(this, 8));
    cameraStatus.setBackgroundColor(0x66000000);
    cam.addView(cameraStatus, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

    LinearLayout bar = Ui.row(this);
    bar.setBackgroundColor(0x99000000);
    int p = Ui.dp(this, 14);
    bar.setPadding(p, p, p, p + Ui.dp(this, 12));
    MaterialButton cancel = Ui.compact(Ui.outlineButton(this, "Abbrechen", v -> onBack()));
    cancel.setTextColor(0xFFFFFFFF);
    shutter = Ui.compact(Ui.button(this, "Seite aufnehmen", v -> takePicture(false)));
    shutter.setBackgroundColor(Ui.GREEN);
    shutter.setTextColor(0xFFFFFFFF);
    doneButton = Ui.compact(Ui.button(this, "Fertig", v -> finishScan()));
    doneButton.setBackgroundColor(Ui.ORANGE);
    doneButton.setTextColor(0xFFFFFFFF);
    bar.addView(cancel, Ui.weight(1));
    LinearLayout.LayoutParams mid = Ui.weight(1.4f);
    mid.leftMargin = Ui.dp(this, 8);
    mid.rightMargin = Ui.dp(this, 8);
    bar.addView(shutter, mid);
    bar.addView(doneButton, Ui.weight(1));
    LinearLayout bottomBox = new LinearLayout(this);
    bottomBox.setOrientation(LinearLayout.VERTICAL);
    LinearLayout upper = Ui.row(this);
    upper.setPadding(p, 0, p, 0);
    autoButton = Ui.compact(Ui.outlineButton(this, "", v -> chooseAuto()));
    autoButton.setTextColor(0xFFFFFFFF);
    autoButton.setBackgroundColor(0x99000000);
    updateAutoButton();
    upper.addView(autoButton, Ui.weight(1));
    nextDocButton = Ui.compact(Ui.outlineButton(this, "＋ Nächstes Dokument", v -> nextDocument()));
    nextDocButton.setTextColor(0xFFFFFFFF);
    nextDocButton.setBackgroundColor(0x99000000);
    LinearLayout.LayoutParams ndp = Ui.weight(1.4f);
    ndp.leftMargin = Ui.dp(this, 8);
    upper.addView(nextDocButton, ndp);
    bottomBox.addView(upper, Ui.matchWrap());
    bottomBox.addView(bar, Ui.matchWrap());
    cam.addView(bottomBox, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    updateDoneButton();
    // Kurzes Aufblitzen: Es wurde ausgeloest
    flash = new View(this);
    flash.setBackgroundColor(0xFFFFFFFF);
    flash.setAlpha(0f);
    flash.setClickable(false);
    cam.addView(flash, new FrameLayout.LayoutParams(-1, -1));

    setupTapToFocus();
    cameraLayer = cam;
    root.addView(cam, new FrameLayout.LayoutParams(-1, -1));

    // Zuschnitt-Ebene
    LinearLayout crop = new LinearLayout(this);
    crop.setOrientation(LinearLayout.VERTICAL);
    crop.setBackgroundColor(0xFF111111);
    cropHint = Ui.text(this, "Ecken zur Perspektivkorrektur ziehen.", 15);
    cropHint.setTextColor(0xFFFFFFFF);
    cropHint.setGravity(Gravity.CENTER);
    cropHint.setPadding(p, Ui.dp(this, 36), p, Ui.dp(this, 8));
    crop.addView(cropHint, Ui.matchWrap());
    cropView = new CropView(this);
    crop.addView(cropView, new LinearLayout.LayoutParams(-1, 0, 1f));

    // Obere Reihe: Werkzeuge, untere Reihe: Entscheidung
    LinearLayout tools = Ui.row(this);
    tools.setPadding(p, 0, p, 0);
    // Filter fuer diese und die naechsten Seiten (merkt sich die Auswahl)
    filterButton = cropTool("", v -> chooseFilter());
    updateFilterButton();
    tools.addView(filterButton, Ui.weight(1.5f));
    LinearLayout.LayoutParams tool = Ui.weight(1);
    tool.leftMargin = Ui.dp(this, 8);
    tools.addView(cropTool("Drehen", v -> rotateCrop()), tool);
    tool = Ui.weight(1.2f);
    tool.leftMargin = Ui.dp(this, 8);
    tools.addView(cropTool("Ganze Seite", v -> fullPage()), tool);
    crop.addView(tools, Ui.matchWrap());

    LinearLayout cropBar = Ui.row(this);
    cropBar.setPadding(p, 0, p, p + Ui.dp(this, 12));
    cropBar.addView(cropTool("Verwerfen", v -> discardCrop()), Ui.weight(1));
    applyButton = Ui.compact(Ui.button(this, "Übernehmen", v -> applyCrop()));
    applyButton.setBackgroundColor(Ui.GREEN);
    applyButton.setTextColor(0xFFFFFFFF);
    LinearLayout.LayoutParams alp = Ui.weight(1.8f);
    alp.leftMargin = Ui.dp(this, 8);
    cropBar.addView(applyButton, alp);
    crop.addView(cropBar, Ui.matchWrap());
    cropLayer = crop;
    cropLayer.setVisibility(View.GONE);
    root.addView(crop, new FrameLayout.LayoutParams(-1, -1));

    setContentView(root);
  }

  private MaterialButton cropTool(String label, View.OnClickListener l) {
    MaterialButton b = Ui.compact(Ui.outlineButton(this, label, l));
    b.setTextColor(0xFFFFFFFF);
    return b;
  }

  // ------------------------------------------------------------------ Automatisch ausloesen

  private void updateAutoButton() {
    String[] labels = {"Auto: Aus ▾", "Auto: Seiten ▾", "Auto: Dokumente ▾"};
    autoButton.setText(labels[settings.autoCapture()]);
  }

  private void chooseAuto() {
    new AlertDialog.Builder(this)
        .setTitle("Automatisch auslösen")
        .setSingleChoiceItems(
            Settings.AUTO_LABELS,
            settings.autoCapture(),
            (d, which) -> {
              settings.setAutoCapture(which);
              updateAutoButton();
              d.dismiss();
              if (which != Settings.AUTO_OFF) notice("Blatt auflegen und ruhig liegen lassen");
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  /** Meldung oben in der Statuszeile. Anders als ein Toast verdeckt sie keine Knoepfe. */
  private void notice(String text) {
    noticeUntil = System.currentTimeMillis() + 2500;
    cameraStatus.setText(text);
  }

  /** Vorschaubild auf ein winziges Graubild verkleinern (fuer "liegt ruhig" und "gewechselt"). */
  private static int[] tiny(Bitmap bmp) {
    // In zwei Schritten: So mittelt Android wirklich und pickt nicht einzelne Punkte heraus
    Bitmap half = Bitmap.createScaledBitmap(bmp, SteadyTrigger.W * 4, SteadyTrigger.H * 4, true);
    Bitmap small = Bitmap.createScaledBitmap(half, SteadyTrigger.W, SteadyTrigger.H, true);
    int[] px = new int[SteadyTrigger.W * SteadyTrigger.H];
    small.getPixels(px, 0, SteadyTrigger.W, 0, 0, SteadyTrigger.W, SteadyTrigger.H);
    for (int i = 0; i < px.length; i++) {
      int c = px[i];
      px[i] = (((c >> 16) & 0xFF) * 3 + ((c >> 8) & 0xFF) * 6 + (c & 0xFF)) / 10;
    }
    if (half != bmp) half.recycle();
    if (small != half) small.recycle();
    return px;
  }

  /** Zuschnitt nach einer automatischen Aufnahme herunterzaehlen und dann uebernehmen. */
  private final Runnable tick =
      new Runnable() {
        @Override
        public void run() {
          if (countdown <= 0) return;
          countdown--;
          if (countdown == 0) {
            applyButton.setText("Übernehmen");
            applyCrop();
          } else {
            applyButton.setText("Übernehmen (" + countdown + ")");
            handler.postDelayed(this, 1000);
          }
        }
      };

  private void startCountdown() {
    countdown = COUNTDOWN_SECONDS;
    applyButton.setText("Übernehmen (" + countdown + ")");
    cropHint.setText("Passt der Rahmen? Zum Anhalten antippen.");
    handler.removeCallbacks(tick);
    handler.postDelayed(tick, 1000);
  }

  private void stopCountdown() {
    if (countdown <= 0) return;
    countdown = 0;
    handler.removeCallbacks(tick);
    applyButton.setText("Übernehmen");
    cropHint.setText("Angehalten. Ecken ziehen oder übernehmen.");
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    if (e.getAction() == MotionEvent.ACTION_DOWN) stopCountdown();
    return super.dispatchTouchEvent(e);
  }

  @Override
  protected void onPause() {
    super.onPause();
    stopCountdown();
  }

  @SuppressLint("ClickableViewAccessibility")
  private void setupTapToFocus() {
    previewView.setOnTouchListener(
        (v, e) -> {
          if (e.getAction() == MotionEvent.ACTION_UP && camera != null) {
            MeteringPoint point =
                previewView.getMeteringPointFactory().createPoint(e.getX(), e.getY());
            camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(point).build());
          }
          return true;
        });
  }

  private void updateDoneButton() {
    int docs = finishedDocs.size() + (pages.isEmpty() ? 0 : 1);
    if (docs > 1) {
      doneButton.setText("Fertig (" + docs + " Dok.)");
    } else {
      int n = pages.isEmpty() && docs == 1 ? finishedDocs.get(0).size() : pages.size();
      doneButton.setText(n == 0 ? "Fertig" : "Fertig (" + n + ")");
    }
    Ui.enable(doneButton, docs > 0);
    if (nextDocButton != null) {
      nextDocButton.setVisibility(!pages.isEmpty() && !singleMode && !importMode ? View.VISIBLE : View.GONE);
    }
  }

  // ------------------------------------------------------------------ Kamera

  private void startCamera() {
    ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
    future.addListener(
        () -> {
          try {
            bindCamera(future.get());
          } catch (Exception e) {
            AppLog.e(this, "Kamera konnte nicht gestartet werden", e);
            Ui.toast(this, "Kamera konnte nicht gestartet werden.");
            finish();
          }
        },
        ContextCompat.getMainExecutor(this));
  }

  private void bindCamera(ProcessCameraProvider provider) {
    ResolutionSelector fourThree =
        new ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build();
    Preview preview = new Preview.Builder().setResolutionSelector(fourThree).build();
    preview.setSurfaceProvider(previewView.getSurfaceProvider());

    imageCapture =
        new ImageCapture.Builder()
            .setResolutionSelector(fourThree)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build();

    ResolutionSelector small =
        new ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                new ResolutionStrategy(
                    new Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build();
    ImageAnalysis analysis =
        new ImageAnalysis.Builder()
            .setResolutionSelector(small)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build();
    analysis.setAnalyzer(cameraExecutor, this::analyze);

    provider.unbindAll();
    camera =
        provider.bindToLifecycle(
            this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis);
  }

  /** Live-Erkennung, hoechstens etwa 4x pro Sekunde. */
  private void analyze(@NonNull ImageProxy image) {
    try {
      long now = System.currentTimeMillis();
      if (detector == null || now - lastAnalysis < 250) return;
      boolean auto = settings.autoCapture() != Settings.AUTO_OFF;
      if (!analyzing && !auto) return;
      lastAnalysis = now;
      Bitmap bmp = Pages.rotate(image.toBitmap(), image.getImageInfo().getRotationDegrees());
      if (!analyzing) {
        // Zuschnitt ist offen: nur merken, ob schon das naechste Blatt aufgelegt wird
        trigger.watch(tiny(bmp));
        bmp.recycle();
        return;
      }
      DocQuadDetector.Quad q = detector.detect(bmp);
      int w = bmp.getWidth();
      int h = bmp.getHeight();
      boolean found = q != null && q.confidence > 0.15;
      // Auch ohne Automatik mitlaufen lassen, damit sie beim Einschalten den Stand kennt
      SteadyTrigger.State state = trigger.feed(found ? q.corners : null, w, h, tiny(bmp), now);
      bmp.recycle();
      overlay.setQuad(found ? q.corners : null, w, h);
      runOnUiThread(
          () -> {
            if (!analyzing || busy) return;
            // Nicht ausloesen, solange ein Fenster darueber liegt
            if (auto && state == SteadyTrigger.State.FIRE && hasWindowFocus()) {
              takePicture(true);
              return;
            }
            if (System.currentTimeMillis() < noticeUntil) return;
            String text = found ? "Dokument erkannt" : "Dokument wird gesucht…";
            if (auto && state == SteadyTrigger.State.HOLD) text = "Ruhig liegen lassen…";
            if (auto && state == SteadyTrigger.State.DONE) text = "Nächstes Blatt auflegen";
            cameraStatus.setText(text);
          });
    } catch (Throwable t) {
      // Live-Vorschau ist nur Hilfe, Fehler ignorieren
    } finally {
      image.close();
    }
  }

  private void takePicture(boolean auto) {
    if (imageCapture == null || busy || cropLayer.getVisibility() == View.VISIBLE) return;
    busy = true;
    autoShot = auto;
    trigger.captured();
    Ui.enable(shutter, false);
    cameraStatus.setText("Aufnahme…");
    imageCapture.takePicture(
        cameraExecutor,
        new ImageCapture.OnImageCapturedCallback() {
          @Override
          public void onCaptureSuccess(@NonNull ImageProxy image) {
            Bitmap bmp;
            try {
              int rot = image.getImageInfo().getRotationDegrees();
              bmp = Pages.rotate(Pages.scaleDown(image.toBitmap(), WORK_MAX_SIDE), rot);
              runOnUiThread(() -> flash());
            } catch (Throwable t) {
              AppLog.e(ScanActivity.this, "Foto konnte nicht gelesen werden", t);
              runOnUiThread(() -> captureFailed());
              return;
            } finally {
              image.close();
            }
            prepareCrop(bmp);
          }

          @Override
          public void onError(@NonNull ImageCaptureException e) {
            AppLog.e(ScanActivity.this, "Aufnahme fehlgeschlagen", e);
            runOnUiThread(() -> captureFailed());
          }
        });
  }

  private void captureFailed() {
    busy = false;
    Ui.enable(shutter, true);
    notice("Aufnahme fehlgeschlagen. Bitte erneut versuchen.");
  }

  private void flash() {
    flash.setAlpha(0.7f);
    flash.animate().alpha(0f).setDuration(250).start();
  }

  // ------------------------------------------------------------------ Zuschnitt

  /** Ecken erkennen und feinjustieren (Hintergrund), dann Zuschnitt zeigen. */
  private void prepareCrop(Bitmap bmp) {
    analyzing = false;
    workExecutor.execute(
        () -> {
          double[][] corners = null;
          if (detector != null) {
            DocQuadDetector.Quad q = detector.detectAndRefine(bmp);
            if (q != null) corners = q.corners;
          }
          final double[][] c = corners;
          runOnUiThread(() -> showCrop(bmp, c));
        });
  }

  private void showCrop(Bitmap bmp, double[][] corners) {
    if (cropBitmap != null && cropBitmap != bmp) cropBitmap.recycle();
    cropBitmap = bmp;
    boolean found = corners != null;
    if (corners == null) {
      cropHint.setText("Keine klaren Kanten. Ecken bitte ziehen.");
      corners = insetQuad(bmp.getWidth(), bmp.getHeight());
    } else {
      cropHint.setText("Ecken zur Perspektivkorrektur ziehen.");
    }
    cropView.setImage(bmp, corners);
    cameraLayer.setVisibility(View.GONE);
    cropLayer.setVisibility(View.VISIBLE);
    busy = false;
    applyButton.setText("Übernehmen");
    // Von selbst uebernehmen nur, wenn der Rahmen wirklich nach einem Blatt aussieht
    if (autoShot && found) {
      if (SteadyTrigger.looksLikeSheet(corners, bmp.getWidth(), bmp.getHeight())) startCountdown();
      else cropHint.setText("Rahmen sieht schief aus. Ecken bitte prüfen.");
    }
    autoShot = false;
  }

  private static double[][] insetQuad(int w, int h) {
    double mx = w * 0.08;
    double my = h * 0.08;
    return new double[][] {{mx, my}, {w - mx, my}, {w - mx, h - my}, {mx, h - my}};
  }

  private void fullPage() {
    if (cropBitmap == null) return;
    cropView.setImage(cropBitmap, Pages.fullQuad(cropBitmap.getWidth(), cropBitmap.getHeight()));
  }

  private void rotateCrop() {
    if (cropBitmap == null || busy) return;
    double[][] q = Pages.rotateQuad90(cropView.getQuad(), cropBitmap.getHeight());
    Bitmap rotated = Pages.rotate(cropBitmap, 90);
    cropBitmap = rotated;
    cropView.setImage(rotated, q);
  }

  private void updateFilterButton() {
    int m = Math.max(0, Math.min(Settings.COLOR_LABELS.length - 1, settings.colorMode()));
    filterButton.setText("Filter: " + Settings.COLOR_LABELS[m] + " ▾");
  }

  private void chooseFilter() {
    new androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle("Filter")
        .setSingleChoiceItems(
            Settings.COLOR_LABELS,
            settings.colorMode(),
            (d, which) -> {
              settings.setColorMode(which);
              updateFilterButton();
              d.dismiss();
            })
        .show();
  }

  private void applyCrop() {
    if (cropBitmap == null || busy) return;
    if (!cropView.isQuadValid()) {
      Ui.toast(this, "Reihenfolge der vier Ecken beachten.");
      return;
    }
    busy = true;
    cropHint.setText("Seite speichern…");
    final Bitmap src = cropBitmap;
    final double[][] quad = cropView.getQuad();
    final int q = settings.quality();
    final int filter = settings.colorMode();
    workExecutor.execute(
        () -> {
          try {
            Bitmap page = Pages.warp(src, quad, Settings.QUALITY_MAX_SIDE[q]);
            page = Pages.applyFilter(page, filter);
            // Schwarzweiss-Seiten tragen "_sw" im Namen: das PDF bettet sie als 1-Bit-Bild ein
            String name =
                String.format(
                    filter == ImageFilters.BW ? "page_%03d_sw.jpg" : "page_%03d.jpg", pages.size() + 1);
            File f = new File(docDir, name);
            Pages.saveJpeg(page, f, Settings.QUALITY_JPEG[q]);
            page.recycle();
            runOnUiThread(
                () -> {
                  pages.add(f.getAbsolutePath());
                  afterPageSaved();
                });
          } catch (Throwable t) {
            AppLog.e(this, "Seite konnte nicht gespeichert werden", t);
            runOnUiThread(
                () -> {
                  busy = false;
                  Ui.toast(this, "Seite konnte nicht gespeichert werden.");
                });
          }
        });
  }

  private void afterPageSaved() {
    busy = false;
    if (cropBitmap != null) {
      cropBitmap.recycle();
      cropBitmap = null;
    }
    updateDoneButton();
    if (singleMode && !pages.isEmpty()) {
      handedOver = true;
      setResult(RESULT_OK, new Intent().putExtra(RESULT_PAGE, pages.get(0)));
      finish();
      return;
    }
    if (importMode) {
      nextImport();
    } else {
      backToCamera();
      if (!singleMode && settings.autoCapture() == Settings.AUTO_DOCS) nextDocument();
      else notice("✓ Seite " + pages.size() + " gespeichert");
    }
  }

  private void discardCrop() {
    if (busy) return;
    stopCountdown();
    if (cropBitmap != null) {
      cropBitmap.recycle();
      cropBitmap = null;
    }
    if (importMode) nextImport();
    else backToCamera();
  }

  private void backToCamera() {
    cropLayer.setVisibility(View.GONE);
    cameraLayer.setVisibility(View.VISIBLE);
    Ui.enable(shutter, true);
    cameraStatus.setText("Dokument wird gesucht…");
    overlay.setQuad(null, 0, 0);
    analyzing = true;
  }

  // ------------------------------------------------------------------ Import

  private void nextImport() {
    if (importQueue.isEmpty()) {
      if (pages.isEmpty()) {
        finish();
      } else {
        finishScan();
      }
      return;
    }
    Uri uri = importQueue.remove(0);
    busy = true;
    cropHint.setText("Import läuft…");
    cropLayer.setVisibility(View.VISIBLE);
    workExecutor.execute(
        () -> {
          try {
            Bitmap bmp = Pages.decodeScaled(this, uri, WORK_MAX_SIDE);
            prepareCrop(bmp);
          } catch (Exception e) {
            AppLog.e(this, "Bild konnte nicht importiert werden", e);
            runOnUiThread(
                () -> {
                  busy = false;
                  Ui.toast(this, "Bild konnte nicht gelesen werden.");
                  nextImport();
                });
          }
        });
  }

  // ------------------------------------------------------------------ Ende

  /** Stapel-Scan: aktuelles Dokument abschliessen und mit dem naechsten beginnen. */
  private void nextDocument() {
    if (pages.isEmpty() || busy) return;
    finishedDocs.add(new ArrayList<>(pages));
    pages.clear();
    docDir = new File(sessionDir, "doc_" + (finishedDocs.size() + 1));
    docDir.mkdirs();
    updateDoneButton();
    notice("✓ Dokument " + finishedDocs.size() + " fertig. Nächstes auflegen");
  }

  private void finishScan() {
    if (busy) return;
    if (!pages.isEmpty()) {
      finishedDocs.add(new ArrayList<>(pages));
      pages.clear();
    }
    if (finishedDocs.isEmpty()) return;
    // Alle gescannten Dokumente nacheinander pruefen
    ArrayList<String> queue = new ArrayList<>();
    for (ArrayList<String> doc : finishedDocs) {
      queue.add(ReviewActivity.QUEUE_PAGES + String.join("|", doc));
    }
    handedOver = true;
    ReviewActivity.startQueue(this, queue);
    finish();
  }

  private void onBack() {
    if (cropLayer.getVisibility() == View.VISIBLE && !importMode) {
      discardCrop();
      return;
    }
    if (pages.isEmpty() && finishedDocs.isEmpty()) {
      finish();
      return;
    }
    if (singleMode) {
      finish();
      return;
    }
    int docs = finishedDocs.size() + (pages.isEmpty() ? 0 : 1);
    new AlertDialog.Builder(this)
        .setTitle("Scan verwerfen?")
        .setMessage(
            docs > 1
                ? docs + " Dokumente wurden noch nicht gespeichert."
                : "Das Dokument wurde noch nicht gespeichert.")
        .setPositiveButton("Verwerfen", (d, w) -> finish())
        .setNeutralButton("Fertig", (d, w) -> finishScan())
        .setNegativeButton("Zurück", null)
        .show();
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    handler.removeCallbacksAndMessages(null);
    cameraExecutor.shutdown();
    workExecutor.shutdown();
    if (cropBitmap != null) cropBitmap.recycle();
    if (isFinishing() && !handedOver) deleteDir(sessionDir);
  }

  /** Ordner samt Inhalt (auch Unterordner) loeschen. */
  static void deleteDir(File dir) {
    if (dir == null || !dir.exists()) return;
    File[] files = dir.listFiles();
    if (files != null) {
      for (File f : files) {
        if (f.isDirectory()) deleteDir(f);
        else f.delete();
      }
    }
    dir.delete();
  }
}
