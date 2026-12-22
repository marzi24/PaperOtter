package de.papernest.drive;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** PDF direkt in PaperOtter anzeigen: Seiten blaettern, zoomen, im Text suchen. */
public class PdfViewerActivity extends AppCompatActivity {

  static final String EXTRA_FILE = "file";
  static final String EXTRA_TITLE = "title";
  static final String EXTRA_DRIVE_ID = "driveId";
  /** Knopf "In PaperOtter aufnehmen" zeigen. */
  static final String EXTRA_CAPTURE = "capture";
  /** Drive-Original, das nach dem Ablegen in den Papierkorb kommt. */
  static final String EXTRA_SOURCE_DRIVE = "sourceDrive";
  /** Bisheriger Drive-Ordner (nur "Nicht erfasst"): Ablage bleibt dort, falls gewuenscht. */
  static final String EXTRA_SOURCE_FOLDER_ID = "sourceFolderId";
  static final String EXTRA_SOURCE_FOLDER_PATH = "sourceFolderPath";

  private static final int MENU_SEARCH = 1;
  private static final int MENU_SHARE = 2;
  private static final int MENU_EXTERNAL = 3;
  private static final int MENU_DRIVE = 4;

  /** Viewer fuer eine lokale PDF-Datei oeffnen (Datei muss unter docs/ oder im Cache share/ liegen). */
  static void show(Context c, File file, String title, String driveFileId) {
    Intent i = new Intent(c, PdfViewerActivity.class);
    i.putExtra(EXTRA_FILE, file.getAbsolutePath());
    i.putExtra(EXTRA_TITLE, title);
    if (driveFileId != null && !driveFileId.isEmpty()) i.putExtra(EXTRA_DRIVE_ID, driveFileId);
    c.startActivity(i);
  }

  /** Noch nicht erfasstes PDF ansehen, mit Knopf zum Aufnehmen. */
  static void showCapture(Context c, File file, String title, String sourceDriveId) {
    showCapture(c, file, title, sourceDriveId, null, null);
  }

  /** Wie oben, mit bisherigem Drive-Ordner (wird beim Pruefen als Ablageort angeboten). */
  static void showCapture(
      Context c, File file, String title, String sourceDriveId, String folderId, String folderPath) {
    Intent i = new Intent(c, PdfViewerActivity.class);
    if (folderId != null && !folderId.isEmpty()) {
      i.putExtra(EXTRA_SOURCE_FOLDER_ID, folderId);
      i.putExtra(EXTRA_SOURCE_FOLDER_PATH, folderPath == null ? "" : folderPath);
    }
    i.putExtra(EXTRA_FILE, file.getAbsolutePath());
    i.putExtra(EXTRA_TITLE, title);
    i.putExtra(EXTRA_CAPTURE, true);
    if (sourceDriveId != null && !sourceDriveId.isEmpty()) {
      i.putExtra(EXTRA_SOURCE_DRIVE, sourceDriveId);
      i.putExtra(EXTRA_DRIVE_ID, sourceDriveId);
    }
    c.startActivity(i);
  }

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable searchLater = this::runSearch;

  private File file;
  private String title;
  private String driveId;
  private boolean capture;
  private String sourceDriveId;
  private String sourceFolderId;
  private String sourceFolderPath;
  private boolean capturing;

  private PdfPagesView pages;
  private TextView pageLabel;
  private TextView status;
  private MaterialButton externalButton;
  private LinearLayout searchBar;
  private EditText searchField;
  private TextView searchCount;

  private PdfSearch search;
  private boolean searchLoading;
  private boolean noTextShown;
  private List<PdfSearch.Hit> hits = new ArrayList<>();
  private int hitIndex = -1;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    Intent intent = getIntent();
    // Von einer anderen App geoeffnet ("Öffnen mit PaperOtter"), z. B. Mail-Anhang oder Download
    Uri incoming =
        Intent.ACTION_VIEW.equals(intent.getAction()) ? intent.getData() : null;
    String path = intent.getStringExtra(EXTRA_FILE);
    if (path == null && incoming == null) {
      finish();
      return;
    }
    if (incoming != null) {
      capture = true;
      title = displayName(incoming);
    } else {
      file = new File(path);
      title = intent.getStringExtra(EXTRA_TITLE);
      if (title == null || title.trim().isEmpty()) title = file.getName();
      capture = intent.getBooleanExtra(EXTRA_CAPTURE, false);
      sourceDriveId = intent.getStringExtra(EXTRA_SOURCE_DRIVE);
      sourceFolderId = intent.getStringExtra(EXTRA_SOURCE_FOLDER_ID);
      sourceFolderPath = intent.getStringExtra(EXTRA_SOURCE_FOLDER_PATH);
    }
    driveId = intent.getStringExtra(EXTRA_DRIVE_ID);
    setTitle(title);

    LinearLayout col = Ui.column(this, 0);

    // Suchleiste (erst sichtbar nach "Suchen")
    searchBar = Ui.row(this);
    int p = Ui.dp(this, 8);
    searchBar.setPadding(p, p / 2, p / 2, p / 2);
    searchBar.setVisibility(View.GONE);
    searchField = Ui.edit(this, "", "Im Dokument suchen");
    searchField.setSingleLine(true);
    searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    searchField.setOnEditorActionListener(
        (v, actionId, ev) -> {
          handler.removeCallbacks(searchLater);
          runSearch();
          hideKeyboard();
          return true;
        });
    searchField.addTextChangedListener(
        Ui.onChange(
            () -> {
              handler.removeCallbacks(searchLater);
              handler.postDelayed(searchLater, 400);
            }));
    searchBar.addView(searchField, Ui.weight(1));
    searchCount = Ui.text(this, "", 13);
    searchCount.setTextColor(Ui.secondaryText(this));
    searchCount.setPadding(p, 0, p / 2, 0);
    searchBar.addView(searchCount);
    searchBar.addView(smallButton("▲", v -> step(-1)));
    searchBar.addView(smallButton("▼", v -> step(1)));
    searchBar.addView(smallButton("✕", v -> closeSearch()));
    col.addView(searchBar);

    FrameLayout frame = new FrameLayout(this);
    pages = new PdfPagesView(this);
    frame.addView(pages, new FrameLayout.LayoutParams(-1, -1));

    pageLabel = Ui.text(this, "", 13);
    pageLabel.setTextColor(0xFFFFFFFF);
    pageLabel.setBackgroundColor(0x99000000);
    pageLabel.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
    pageLabel.setVisibility(View.GONE);
    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    lp.bottomMargin = Ui.dp(this, 20);
    frame.addView(pageLabel, lp);

    LinearLayout center = Ui.column(this, 24);
    center.setGravity(Gravity.CENTER);
    status = Ui.text(this, "PDF wird geöffnet …", 15);
    status.setGravity(Gravity.CENTER);
    center.addView(status);
    externalButton = Ui.outlineButton(this, "In anderer App öffnen", v -> openExternal());
    externalButton.setVisibility(View.GONE);
    center.addView(externalButton, Ui.margins(this, 16, 0));
    frame.addView(center, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

    col.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1f));
    if (capture) {
      LinearLayout bar = Ui.row(this);
      int bp = Ui.dp(this, 12);
      bar.setPadding(bp, bp / 2, bp, bp / 2);
      MaterialButton take = Ui.button(this, "In PaperOtter aufnehmen", v -> captureNow());
      bar.addView(take, Ui.weight(1));
      col.addView(bar);
    }
    setContentView(col);

    pages.setListener(
        (page, count) -> {
          pageLabel.setText(count > 1 ? "Seite " + page + " / " + count : "1 Seite");
          pageLabel.setVisibility(View.VISIBLE);
        });
    if (incoming != null) {
      copyIncoming(incoming, center);
    } else {
      openPages(center);
    }

    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                if (searchBar.getVisibility() == View.VISIBLE) closeSearch();
                else finish();
              }
            });
  }

  private void openPages(LinearLayout center) {
    pages.open(
        file,
        error -> {
          if (isFinishing() || isDestroyed()) return;
          if (error == null) {
            center.setVisibility(View.GONE);
          } else {
            AppLog.e(this, "PDF-Viewer: Öffnen fehlgeschlagen", error);
            status.setText(
                error instanceof SecurityException
                    ? "Das PDF ist mit einem Passwort geschützt und kann hier nicht angezeigt werden."
                    : "Das PDF kann hier nicht angezeigt werden.");
            externalButton.setVisibility(View.VISIBLE);
          }
        });
  }

  /** PDF einer anderen App in den Cache kopieren (PdfRenderer braucht eine Datei). */
  private void copyIncoming(Uri uri, LinearLayout center) {
    io.execute(
        () -> {
          try {
            File dir = new File(getCacheDir(), "share/geoeffnet_" + System.currentTimeMillis());
            dir.mkdirs();
            File dest = new File(dir, safePdfName(title));
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                java.io.OutputStream out = new java.io.FileOutputStream(dest)) {
              if (in == null) throw new java.io.IOException("Datei nicht lesbar");
              byte[] buf = new byte[64 * 1024];
              int n;
              while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            runOnUiThread(
                () -> {
                  if (isFinishing() || isDestroyed()) return;
                  file = dest;
                  openPages(center);
                });
          } catch (Exception e) {
            AppLog.e(this, "PDF-Viewer: Datei einer anderen App nicht lesbar", e);
            runOnUiThread(
                () -> {
                  if (isFinishing() || isDestroyed()) return;
                  status.setText("Die Datei konnte nicht gelesen werden.");
                });
          }
        });
  }

  /** Dateiname ohne Sonderzeichen, hoechstens 100 Zeichen, mit Endung ".pdf". */
  static String safePdfName(String title) {
    String name = title == null ? "" : title.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]", "_").trim();
    name = name.replaceFirst("(?i)\\.pdf$", "");
    if (name.length() > 100) name = name.substring(0, 100).trim();
    return (name.isEmpty() || name.startsWith(".") ? "Dokument" : name) + ".pdf";
  }

  /** Anzeigename einer Datei aus einer anderen App. */
  private String displayName(Uri uri) {
    String name = null;
    try (android.database.Cursor c =
        getContentResolver()
            .query(uri, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) name = c.getString(0);
    } catch (Exception ignored) {
      // dann eben aus dem Pfad
    }
    if (name == null || name.trim().isEmpty()) name = uri.getLastPathSegment();
    if (name == null || name.trim().isEmpty()) name = "Dokument.pdf";
    int slash = name.lastIndexOf('/');
    return slash >= 0 ? name.substring(slash + 1) : name;
  }

  /** In die Pruefung geben: Kopie anlegen, damit die Pruefung sie nach dem Ablegen loeschen kann. */
  private void captureNow() {
    if (file == null || capturing) return;
    capturing = true;
    io.execute(
        () -> {
          try {
            File dir = new File(getCacheDir(), "import_" + System.currentTimeMillis());
            dir.mkdirs();
            File copy = new File(dir, safePdfName(title));
            java.nio.file.Files.copy(
                file.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            ArrayList<String> queue = new ArrayList<>();
            queue.add(
                ReviewActivity.queuePdf(
                    copy.getAbsolutePath(), sourceDriveId, sourceFolderId, sourceFolderPath));
            runOnUiThread(
                () -> {
                  ReviewActivity.startQueue(this, queue);
                  finish();
                });
          } catch (Exception e) {
            AppLog.e(this, "PDF-Viewer: Aufnehmen fehlgeschlagen", e);
            runOnUiThread(
                () -> {
                  capturing = false;
                  Ui.toast(this, "Aufnehmen fehlgeschlagen: " + e.getMessage());
                });
          }
        });
  }

  private MaterialButton smallButton(String text, View.OnClickListener l) {
    MaterialButton b = Ui.outlineButton(this, text, l);
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    int p = Ui.dp(this, 10);
    b.setPadding(p, b.getPaddingTop(), p, b.getPaddingBottom());
    return b;
  }

  // ------------------------------------------------------------------ Menue

  @Override
  public boolean onCreateOptionsMenu(Menu menu) {
    menu.add(0, MENU_SEARCH, 0, "Suchen").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
    menu.add(0, MENU_SHARE, 1, "Teilen");
    menu.add(0, MENU_EXTERNAL, 2, "In anderer App öffnen");
    if (driveId != null) menu.add(0, MENU_DRIVE, 3, "In Google Drive öffnen");
    return true;
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item) {
    switch (item.getItemId()) {
      case MENU_SEARCH:
        openSearch();
        return true;
      case MENU_SHARE:
        share();
        return true;
      case MENU_EXTERNAL:
        openExternal();
        return true;
      case MENU_DRIVE:
        try {
          startActivity(
              new Intent(
                  Intent.ACTION_VIEW, Uri.parse("https://drive.google.com/file/d/" + driveId + "/view")));
        } catch (Exception e) {
          Ui.toast(this, "Keine App zum Öffnen gefunden.");
        }
        return true;
      default:
        return super.onOptionsItemSelected(item);
    }
  }

  private Uri fileUri() {
    if (file == null) return null;
    try {
      return FileProvider.getUriForFile(this, getPackageName() + ".files", file);
    } catch (IllegalArgumentException e) {
      AppLog.e(this, "PDF-Viewer: Datei nicht freigebbar", e);
      return null;
    }
  }

  private void share() {
    Uri uri = fileUri();
    if (uri == null) {
      Ui.toast(this, "Teilen ist für diese Datei nicht möglich.");
      return;
    }
    Intent i = new Intent(Intent.ACTION_SEND);
    i.setType("application/pdf");
    i.putExtra(Intent.EXTRA_STREAM, uri);
    i.putExtra(Intent.EXTRA_SUBJECT, title);
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    startActivity(Intent.createChooser(i, "PDF teilen"));
  }

  private void openExternal() {
    Uri uri = fileUri();
    if (uri == null) {
      Ui.toast(this, "Öffnen in einer anderen App ist für diese Datei nicht möglich.");
      return;
    }
    Intent i = new Intent(Intent.ACTION_VIEW);
    i.setDataAndType(uri, "application/pdf");
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try {
      startActivity(Intent.createChooser(i, "Öffnen mit"));
    } catch (Exception e) {
      Ui.toast(this, "Keine andere App zum Anzeigen von PDFs gefunden.");
    }
  }

  // ------------------------------------------------------------------ Suche

  private void openSearch() {
    searchBar.setVisibility(View.VISIBLE);
    searchField.requestFocus();
    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
    if (imm != null) imm.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT);
    loadSearch();
  }

  private void closeSearch() {
    handler.removeCallbacks(searchLater);
    hideKeyboard();
    searchBar.setVisibility(View.GONE);
    searchField.setText("");
    hits = new ArrayList<>();
    hitIndex = -1;
    pages.setHits(hits);
    searchCount.setText("");
  }

  private void hideKeyboard() {
    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
    if (imm != null) imm.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
  }

  /** Text des PDFs im Hintergrund lesen (einmal pro Dokument). */
  private void loadSearch() {
    if (search != null || searchLoading || file == null) return;
    searchLoading = true;
    searchCount.setText("…");
    io.execute(
        () -> {
          PdfSearch s;
          try {
            s = PdfSearch.load(file);
          } catch (Throwable t) {
            AppLog.e(this, "PDF-Viewer: Text nicht gelesen", t);
            s = new PdfSearch(new ArrayList<>());
          }
          final PdfSearch result = s;
          runOnUiThread(
              () -> {
                if (isFinishing() || isDestroyed()) return;
                searchLoading = false;
                search = result;
                searchCount.setText("");
                runSearch();
              });
        });
  }

  private void runSearch() {
    if (searchBar.getVisibility() != View.VISIBLE) return;
    if (search == null) {
      loadSearch();
      return;
    }
    String q = searchField.getText().toString().trim();
    if (!search.hasText()) {
      searchCount.setText("kein Text");
      if (!noTextShown && !q.isEmpty()) {
        noTextShown = true;
        Ui.toast(this, "Dieses PDF enthält keinen durchsuchbaren Text (nur Bild).");
      }
      return;
    }
    if (q.isEmpty()) {
      hits = new ArrayList<>();
      hitIndex = -1;
      pages.setHits(hits);
      searchCount.setText("");
      return;
    }
    hits = search.find(q);
    pages.setHits(hits);
    hitIndex = hits.isEmpty() ? -1 : 0;
    if (hitIndex >= 0) pages.showHit(hitIndex);
    updateCount();
  }

  private void step(int d) {
    if (hits.isEmpty()) return;
    hitIndex = (hitIndex + d + hits.size()) % hits.size();
    pages.showHit(hitIndex);
    updateCount();
  }

  private void updateCount() {
    searchCount.setText(hits.isEmpty() ? "0 Treffer" : (hitIndex + 1) + "/" + hits.size());
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    handler.removeCallbacksAndMessages(null);
    if (pages != null) pages.release();
    io.shutdownNow();
  }
}
