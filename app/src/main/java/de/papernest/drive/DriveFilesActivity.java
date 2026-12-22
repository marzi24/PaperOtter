package de.papernest.drive;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * PDFs in Google Drive, die PaperOtter noch nicht erfasst hat: entweder nur der Eingangsordner
 * ("00 Eingang") oder alles andere im Zielordner ("Nicht erfasst"). Ansehen, einzeln oder
 * stapelweise aufnehmen. Nach dem Ablegen kommt das Original in den Papierkorb von Drive.
 */
public class DriveFilesActivity extends AppCompatActivity {

  static final String EXTRA_MODE = "mode";
  static final String MODE_INBOX = "inbox";
  static final String MODE_UNCAPTURED = "uncaptured";
  /** Hoechstens so viele auf einmal in die Pruefung (jedes wird vorher heruntergeladen). */
  private static final int BATCH = 20;

  static void open(Context c, String mode) {
    c.startActivity(new Intent(c, DriveFilesActivity.class).putExtra(EXTRA_MODE, mode));
  }

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private boolean inboxMode;
  private List<DriveInbox.Item> all = new ArrayList<>();
  private final List<DriveInbox.Item> shown = new ArrayList<>();
  private String inboxName = "";
  private boolean loading;
  private boolean busy;
  private long loadedAt;

  private EditText filterField;
  private TextView status;
  private MaterialButton batchButton;
  private Adapter adapter;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    inboxMode = MODE_INBOX.equals(getIntent().getStringExtra(EXTRA_MODE));
    setTitle(inboxMode ? "Eingang" : "Nicht erfasst");

    LinearLayout col = Ui.column(this, 16);
    TextView info =
        Ui.text(
            this,
            inboxMode
                ? "PDFs, die du in Google Drive in den Eingangsordner gelegt hast (z. B. vom PC oder"
                    + " aus Mails). Antippen zum Ansehen, dann „In PaperOtter aufnehmen“. Nach dem"
                    + " Ablegen kommt das Original in den Papierkorb von Drive."
                : "PDFs in deinem Zielordner in Google Drive, die nicht über PaperOtter abgelegt"
                    + " wurden (z. B. alte Dokumente oder selbst hochgeladene). Antippen zum Ansehen,"
                    + " dann „In PaperOtter aufnehmen“. Die Datei bleibt dabei in ihrem Ordner (lässt"
                    + " sich beim Prüfen ändern); das alte Original kommt in den Papierkorb von Drive"
                    + " (30 Tage wiederherstellbar).",
            13);
    info.setTextColor(Ui.secondaryText(this));
    col.addView(info);

    filterField = Ui.edit(this, "", "Filtern: Name oder Ordner …");
    filterField.addTextChangedListener(Ui.onChange(this::applyFilter));
    col.addView(filterField, Ui.margins(this, 8, 0));

    LinearLayout buttons = Ui.row(this);
    batchButton = Ui.outlineButton(this, "Aufnehmen", v -> askBatch());
    Ui.enable(batchButton, false);
    MaterialButton reload = Ui.outlineButton(this, "Aktualisieren", v -> load());
    buttons.addView(batchButton, Ui.weight(1.3f));
    LinearLayout.LayoutParams lp = Ui.weight(1);
    lp.leftMargin = Ui.dp(this, 8);
    buttons.addView(reload, lp);
    col.addView(buttons, Ui.margins(this, 4, 4));

    status = Ui.text(this, "", 13);
    status.setTextColor(Ui.secondaryText(this));
    col.addView(status);

    ListView list = new ListView(this);
    adapter = new Adapter();
    list.setAdapter(adapter);
    list.setDividerHeight(Ui.dp(this, 1));
    list.setOnItemClickListener((p, v, pos, id) -> view(shown.get(pos)));
    list.setOnItemLongClickListener(
        (p, v, pos, id) -> {
          menu(shown.get(pos));
          return true;
        });
    col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
    setContentView(col);
    load();
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (loadedAt == 0) return;
    // Nach einer Aufnahme: "wird aufgenommen" aktualisieren, Liste ab und zu neu laden
    if (System.currentTimeMillis() - loadedAt > 30_000) {
      load();
    } else {
      Set<String> pending = DriveInbox.pendingSources(this);
      for (DriveInbox.Item it : all) it.pending = pending.contains(it.id);
      applyFilter();
    }
  }

  // ------------------------------------------------------------------ Laden

  private void load() {
    if (loading) return;
    Settings s = new Settings(this);
    if (!s.useDrive() || !s.driveConnected()) {
      status.setText("Google Drive ist nicht verbunden (Einstellungen).");
      return;
    }
    loading = true;
    status.setText("Suche in Google Drive …");
    io.execute(
        () -> {
          try {
            DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
            String root = new DriveArchive(this, s, api).root();
            DriveInbox.Scan scan = DriveInbox.scan(this, api, root);
            if (inboxMode) {
              int open = 0;
              for (DriveInbox.Item it : scan.inbox) if (!it.pending) open++;
              DriveInbox.remember(this, scan.inboxName.isEmpty() ? -1 : open);
            }
            ui(
                () -> {
                  loading = false;
                  loadedAt = System.currentTimeMillis();
                  all = inboxMode ? scan.inbox : scan.uncaptured;
                  inboxName = scan.inboxName;
                  applyFilter();
                });
          } catch (Exception e) {
            AppLog.e(this, "Drive-Dateien nicht geladen", e);
            ui(
                () -> {
                  loading = false;
                  status.setText("Laden fehlgeschlagen: " + e.getMessage());
                });
          }
        });
  }

  private void applyFilter() {
    String q = filterField.getText().toString().trim().toLowerCase(Locale.ROOT);
    shown.clear();
    for (DriveInbox.Item it : all) {
      if (q.isEmpty()
          || it.name.toLowerCase(Locale.ROOT).contains(q)
          || it.folderPath.toLowerCase(Locale.ROOT).contains(q)) {
        shown.add(it);
      }
    }
    adapter.notifyDataSetChanged();
    int open = openItems().size();
    if (loadedAt == 0) return;
    if (inboxMode && inboxName.isEmpty()) {
      status.setText(
          "Kein Eingangsordner gefunden. Lege im Zielordner in Drive einen Ordner „00 Eingang“ (oder"
              + " „Eingang“) an.");
    } else if (all.isEmpty()) {
      status.setText(inboxMode ? "Der Eingang ist leer." : "Alles erfasst – keine fremden PDFs gefunden.");
    } else {
      status.setText(
          shown.size()
              + (shown.size() == 1 ? " PDF" : " PDFs")
              + (shown.size() < all.size() ? " (von " + all.size() + ")" : "")
              + (inboxMode ? " in „" + inboxName + "“" : "")
              + " · lange drücken für mehr");
    }
    batchButton.setText(
        open == 0 ? "Aufnehmen" : open > BATCH ? "Nächste " + BATCH + " aufnehmen" : "Alle " + open + " aufnehmen");
    Ui.enable(batchButton, open > 0 && !busy);
  }

  /** Angezeigte Eintraege, die nicht schon aufgenommen werden. */
  private List<DriveInbox.Item> openItems() {
    List<DriveInbox.Item> out = new ArrayList<>();
    for (DriveInbox.Item it : shown) if (!it.pending) out.add(it);
    return out;
  }

  // ------------------------------------------------------------------ Aktionen

  private void menu(DriveInbox.Item it) {
    String[] labels = {"Ansehen", "Aufnehmen (prüfen und ablegen)", "In Google Drive öffnen"};
    new AlertDialog.Builder(this)
        .setTitle(it.name)
        .setItems(
            labels,
            (d, w) -> {
              if (w == 0) view(it);
              else if (w == 1) captureList(java.util.Collections.singletonList(it));
              else openInDrive(it);
            })
        .show();
  }

  private void openInDrive(DriveInbox.Item it) {
    try {
      startActivity(
          new Intent(Intent.ACTION_VIEW, Uri.parse("https://drive.google.com/file/d/" + it.id + "/view")));
    } catch (Exception e) {
      Ui.toast(this, "Keine App zum Öffnen gefunden.");
    }
  }

  /** Herunterladen und im Viewer zeigen (mit Knopf zum Aufnehmen). */
  private void view(DriveInbox.Item it) {
    if (busy) return;
    busy = true;
    status.setText("Lade „" + it.name + "“ …");
    io.execute(
        () -> {
          try {
            DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
            File dir = new File(getCacheDir(), "share/drive_" + it.id);
            File f = DriveInbox.download(api, it.id, it.name, dir);
            ui(
                () -> {
                  busy = false;
                  applyFilter();
                  if (it.pending) PdfViewerActivity.show(this, f, it.name, it.id);
                  else if (inboxMode) PdfViewerActivity.showCapture(this, f, it.name, it.id);
                  else
                    PdfViewerActivity.showCapture(
                        this, f, it.name, it.id, it.parentId, it.folderPath);
                });
          } catch (Exception e) {
            AppLog.e(this, "Drive-PDF nicht geladen: " + it.name, e);
            ui(
                () -> {
                  busy = false;
                  applyFilter();
                  status.setText("Laden fehlgeschlagen: " + e.getMessage());
                });
          }
        });
  }

  private void askBatch() {
    List<DriveInbox.Item> open = openItems();
    if (open.isEmpty()) return;
    List<DriveInbox.Item> batch = open.size() > BATCH ? open.subList(0, BATCH) : open;
    final List<DriveInbox.Item> chosen = new ArrayList<>(batch);
    new AlertDialog.Builder(this)
        .setTitle(chosen.size() + (chosen.size() == 1 ? " PDF aufnehmen?" : " PDFs aufnehmen?"))
        .setMessage(
            "Die PDFs werden heruntergeladen und nacheinander geprüft – wie beim Import. Nach dem"
                + " Ablegen kommt jeweils das Original in den Papierkorb von Drive. Verwirfst du eins"
                + " beim Prüfen, bleibt sein Original unverändert in Drive.")
        .setPositiveButton("Aufnehmen", (d, w) -> captureList(chosen))
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  /** Herunterladen und in die Pruefung geben. */
  private void captureList(List<DriveInbox.Item> items) {
    if (busy || items.isEmpty()) return;
    busy = true;
    Ui.enable(batchButton, false);
    io.execute(
        () -> {
          ArrayList<String> queue = new ArrayList<>();
          String error = null;
          try {
            DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
            File dir = new File(getCacheDir(), "import_" + System.currentTimeMillis());
            int n = 0;
            for (DriveInbox.Item it : items) {
              n++;
              final String line = "Lade " + n + " von " + items.size() + " …";
              ui(() -> status.setText(line));
              File sub = new File(dir, String.valueOf(n));
              try {
                File f = DriveInbox.download(api, it.id, it.name, sub);
                // "Nicht erfasst": bisherigen Ordner mitgeben (bleibt Ablageort, falls gewuenscht);
                // Eingang: normal nach dem Ablage-Profil einsortieren
                queue.add(
                    inboxMode
                        ? ReviewActivity.queuePdf(f.getAbsolutePath(), it.id)
                        : ReviewActivity.queuePdf(
                            f.getAbsolutePath(), it.id, it.parentId, it.folderPath));
              } catch (Exception e) {
                AppLog.e(this, "Drive-PDF nicht geladen: " + it.name, e);
                error = e.getMessage();
              }
            }
          } catch (Exception e) {
            AppLog.e(this, "Aufnehmen: Drive nicht erreichbar", e);
            error = e.getMessage();
          }
          final String err = error;
          ui(
              () -> {
                busy = false;
                applyFilter();
                if (queue.isEmpty()) {
                  status.setText("Laden fehlgeschlagen" + (err != null ? ": " + err : ""));
                  return;
                }
                if (err != null) Ui.toast(this, "Nicht alle PDFs geladen: " + err);
                DriveInbox.invalidate(this);
                ReviewActivity.startQueue(this, queue);
              });
        });
  }

  private void ui(Runnable r) {
    runOnUiThread(
        () -> {
          if (!isFinishing() && !isDestroyed()) r.run();
        });
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.shutdownNow();
  }

  // ------------------------------------------------------------------ Liste

  private static String date(String iso) {
    if (iso == null || iso.length() < 10) return "";
    return iso.substring(8, 10) + "." + iso.substring(5, 7) + "." + iso.substring(0, 4);
  }

  private static String size(long bytes) {
    if (bytes <= 0) return "";
    if (bytes < 1024 * 1024) return Math.max(1, bytes / 1024) + " KB";
    return String.format(Locale.GERMANY, "%.1f MB", bytes / (1024.0 * 1024.0));
  }

  private final class Adapter extends BaseAdapter {
    @Override
    public int getCount() {
      return shown.size();
    }

    @Override
    public Object getItem(int position) {
      return shown.get(position);
    }

    @Override
    public long getItemId(int position) {
      return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
      Context c = DriveFilesActivity.this;
      LinearLayout row;
      TextView title;
      TextView sub;
      if (convertView instanceof LinearLayout && ((LinearLayout) convertView).getChildCount() == 2) {
        row = (LinearLayout) convertView;
        title = (TextView) row.getChildAt(0);
        sub = (TextView) row.getChildAt(1);
      } else {
        row = Ui.column(c, 0);
        int p = Ui.dp(c, 10);
        row.setPadding(0, p, 0, p);
        title = Ui.text(c, "", 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        sub = Ui.text(c, "", 13);
        sub.setTextColor(Ui.secondaryText(c));
        row.addView(title);
        row.addView(sub);
      }
      DriveInbox.Item it = shown.get(position);
      title.setText(it.name);
      StringBuilder sb = new StringBuilder();
      if (!inboxMode) sb.append(it.folderPath.isEmpty() ? "(Hauptordner)" : it.folderPath);
      String d = date(it.modified);
      if (!d.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(d);
      String sz = size(it.size);
      if (!sz.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(sz);
      if (it.pending) sb.append(" · wird gerade aufgenommen");
      sub.setText(sb.toString());
      row.setAlpha(it.pending ? 0.5f : 1f);
      return row;
    }
  }
}
