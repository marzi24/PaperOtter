package de.papernest.drive;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/**
 * Archiv-Ansicht: alle Dokumente des Archivs (aus den Metadaten in Drive) mit Suche und Filtern.
 *
 * <p>Die Metadaten werden zwischengespeichert; beim Oeffnen werden nur neue oder geaenderte
 * Dateien aus Drive geladen. Die Suche "Im PDF-Text" nutzt die Volltextsuche von Google Drive.
 */
public class ArchiveActivity extends AppCompatActivity {

  private static final String CACHE = "archiv-index.json";

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  /** Metadaten-Datei-ID -> Eintrag */
  private final Map<String, ArchiveIndex.Entry> entries = new LinkedHashMap<>();
  private final ArchiveIndex.Filter filter = new ArchiveIndex.Filter();
  private List<ArchiveIndex.Entry> shown = new ArrayList<>();

  private EditText search;
  private Spinner profileSpinner;
  private Spinner categorySpinner;
  private Spinner typeSpinner;
  private Spinner yearSpinner;
  private Spinner statusSpinner;
  private static final String[] STATUS_LABELS = {
    "Alle Dokumente", "Nur offene (Fristen)", "Nur steuerrelevante", "Nicht mehr in Drive"
  };
  private static final String[] STATUS_KEYS = {"", "offen", "steuer", "fehlt"};
  /** Nur Archiv-Ansicht: Eintraege, deren PDF nicht mehr in Drive ist (Status-Filter). */
  private boolean onlyMissing;
  /** Drive-Datei-ID -> "trashed" (Papierkorb) oder "gone" (geloescht). */
  private final Map<String, String> missing = new java.util.HashMap<>();
  private TextView status;
  private TextView summary;
  private MaterialButton textSearchButton;
  /** Eingang / Nicht erfasst (nur mit Google Drive). */
  private LinearLayout driveRow;
  private Adapter adapter;
  private String token;
  /** Quelle der Archiv-Ansicht: Google Drive oder NAS (nur NAS-Modus). */
  private boolean fromNas;
  private boolean syncing;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setTitle("Archiv");

    LinearLayout col = Ui.column(this, 16);
    search = Ui.edit(this, "", "Suchen: Absender, Betreff, Betrag, Nummer …");
    search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    search.addTextChangedListener(
        Ui.onChange(
            () -> {
              filter.textHits = null; // Volltext-Treffer gelten nur fuer den gesuchten Begriff
              Ui.enable(textSearchButton, !fromNas && !search.getText().toString().trim().isEmpty());
              refresh();
            }));
    search.setOnEditorActionListener(
        (v, actionId, ev) -> {
          if (actionId == EditorInfo.IME_ACTION_SEARCH) {
            if (!fromNas) searchPdfText();
            return true;
          }
          return false;
        });
    col.addView(search, Ui.matchWrap());

    LinearLayout row1 = Ui.row(this);
    profileSpinner = Ui.spinner(this, new String[] {"Alle Profile"}, 0);
    categorySpinner = Ui.spinner(this, new String[] {"Alle Kategorien"}, 0);
    row1.addView(profileSpinner, Ui.weight(1));
    row1.addView(categorySpinner, Ui.weight(1));
    col.addView(row1, Ui.margins(this, 4, 0));
    LinearLayout row2 = Ui.row(this);
    typeSpinner = Ui.spinner(this, new String[] {"Alle Typen"}, 0);
    yearSpinner = Ui.spinner(this, new String[] {"Alle Jahre"}, 0);
    row2.addView(typeSpinner, Ui.weight(1));
    row2.addView(yearSpinner, Ui.weight(1));
    col.addView(row2, Ui.matchWrap());
    statusSpinner = Ui.spinner(this, STATUS_LABELS, 0);
    col.addView(statusSpinner, Ui.matchWrap());

    LinearLayout buttons = Ui.row(this);
    textSearchButton = Ui.outlineButton(this, "Im PDF-Text suchen", v -> searchPdfText());
    Ui.enable(textSearchButton, false);
    MaterialButton reload = Ui.outlineButton(this, "Aktualisieren", v -> sync());
    buttons.addView(textSearchButton, Ui.weight(1.3f));
    LinearLayout.LayoutParams lp = Ui.weight(1);
    lp.leftMargin = Ui.dp(this, 8);
    buttons.addView(reload, lp);
    col.addView(buttons, Ui.margins(this, 4, 4));
    col.addView(Ui.outlineButton(this, "Steuer-Paket erstellen …", v -> taxExport()), Ui.margins(this, 0, 4));
    driveRow = Ui.row(this);
    driveRow.addView(
        Ui.outlineButton(this, "Eingang", v -> DriveFilesActivity.open(this, DriveFilesActivity.MODE_INBOX)),
        Ui.weight(1));
    LinearLayout.LayoutParams lp2 = Ui.weight(1);
    lp2.leftMargin = Ui.dp(this, 8);
    driveRow.addView(
        Ui.outlineButton(
            this, "Nicht erfasst", v -> DriveFilesActivity.open(this, DriveFilesActivity.MODE_UNCAPTURED)),
        lp2);
    col.addView(driveRow, Ui.margins(this, 0, 4));

    summary = Ui.text(this, "", 14);
    col.addView(summary);
    status = Ui.text(this, "", 13);
    status.setTextColor(Ui.secondaryText(this));
    col.addView(status);

    ListView list = new ListView(this);
    adapter = new Adapter();
    list.setAdapter(adapter);
    list.setDividerHeight(Ui.dp(this, 1));
    list.setOnItemClickListener((p, v, pos, id) -> open(shown.get(pos)));
    list.setOnItemLongClickListener(
        (p, v, pos, id) -> {
          menu(shown.get(pos));
          return true;
        });
    col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
    setContentView(NavBar.wrap(this, col, NavBar.ARCHIVE));

    AdapterView.OnItemSelectedListener l =
        new AdapterView.OnItemSelectedListener() {
          @Override
          public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            readSpinners();
            refresh();
          }

          @Override
          public void onNothingSelected(AdapterView<?> parent) {}
        };
    profileSpinner.setOnItemSelectedListener(l);
    categorySpinner.setOnItemSelectedListener(l);
    typeSpinner.setOnItemSelectedListener(l);
    yearSpinner.setOnItemSelectedListener(l);
    statusSpinner.setOnItemSelectedListener(l);

    status.setText("Archiv wird geladen …");
    io.execute(
        () -> {
          Map<String, ArchiveIndex.Entry> cached = loadCache();
          runOnUiThread(
              () -> {
                entries.putAll(cached);
                updateSpinners();
                refresh();
                sync();
              });
        });
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.shutdownNow();
  }

  // ---------------- Laden ----------------

  private File cacheFile() {
    return new File(getFilesDir(), CACHE);
  }

  /** Zwischenspeicher: { root, items: { metaFileId: { m: geaendert, j: Inhalt } } } */
  private Map<String, ArchiveIndex.Entry> loadCache() {
    Map<String, ArchiveIndex.Entry> out = new LinkedHashMap<>();
    JSONObject c = Store.parseObject(Store.readText(cacheFile().getAbsolutePath()));
    if (!sourceKey(new Settings(this)).equals(c.optString("root"))) return out;
    JSONObject items = c.optJSONObject("items");
    if (items == null) return out;
    for (java.util.Iterator<String> it = items.keys(); it.hasNext(); ) {
      String id = it.next();
      JSONObject i = items.optJSONObject(id);
      if (i == null) continue;
      ArchiveIndex.Entry e = ArchiveIndex.parse(id, i.optString("j"));
      if (e != null) out.put(id, e);
    }
    return out;
  }

  /** Kennung der Quelle fuer den Zwischenspeicher. */
  private String sourceKey(Settings s) {
    fromNas = !s.useDrive();
    return fromNas ? "nas:" + s.nasHost() + "/" + s.nasShare() : s.rootFolderId();
  }

  /** Metadaten-Dateien auflisten und lesen – in Drive oder auf dem NAS. */
  private interface Source {
    List<DriveApi.FileInfo> list() throws Exception;

    String read(String id) throws Exception;
  }

  private void sync() {
    if (syncing) return;
    Settings s = new Settings(this);
    String key = sourceKey(s);
    Ui.enable(textSearchButton, !fromNas && !search.getText().toString().trim().isEmpty());
    textSearchButton.setVisibility(fromNas ? View.GONE : View.VISIBLE);
    driveRow.setVisibility(fromNas ? View.GONE : View.VISIBLE);
    if (!fromNas && !s.driveConnected()) {
      status.setText("Google Drive ist nicht verbunden (Einstellungen).");
      return;
    }
    if (fromNas && !s.nasConfigured()) {
      status.setText("NAS ist nicht eingerichtet (Einstellungen).");
      return;
    }
    syncing = true;
    status.setText(fromNas ? "Abgleich mit dem NAS …" : "Abgleich mit Google Drive …");
    io.execute(
        () -> {
          Nas nas = null;
          try {
            Source src;
            if (fromNas) {
              Nas n = new Nas(s);
              nas = n;
              src =
                  new Source() {
                    @Override
                    public List<DriveApi.FileInfo> list() throws Exception {
                      List<DriveApi.FileInfo> out = new ArrayList<>();
                      for (Nas.Entry e : n.list(NasArchive.META)) {
                        if (e.dir) continue;
                        out.add(
                            new DriveApi.FileInfo(
                                NasArchive.META + e.name, e.name, e.modified + ":" + e.size));
                      }
                      return out;
                    }

                    @Override
                    public String read(String id) throws Exception {
                      return n.readText(id);
                    }
                  };
            } else {
              token = DriveAuth.tokenBlocking(this);
              DriveApi api = new DriveApi(token);
              String metaDir = new DriveArchive(this, s, api).metadataFolderId();
              if (metaDir == null) {
                ui(() -> done("Noch keine Dokumente im Archiv."));
                return;
              }
              src =
                  new Source() {
                    @Override
                    public List<DriveApi.FileInfo> list() throws Exception {
                      return api.listFiles(metaDir);
                    }

                    @Override
                    public String read(String id) throws Exception {
                      return api.downloadText(id);
                    }
                  };
            }
            JSONObject cache = Store.parseObject(Store.readText(cacheFile().getAbsolutePath()));
            JSONObject items =
                key.equals(cache.optString("root")) && cache.optJSONObject("items") != null
                    ? cache.optJSONObject("items")
                    : new JSONObject();

            List<DriveApi.FileInfo> files = src.list();
            List<DriveApi.FileInfo> changed = new ArrayList<>();
            Set<String> present = new HashSet<>();
            for (DriveApi.FileInfo f : files) {
              if (!f.name.toLowerCase(java.util.Locale.ROOT).endsWith(".json")) continue;
              present.add(f.id);
              JSONObject old = items.optJSONObject(f.id);
              if (old == null || !f.modified.equals(old.optString("m"))) changed.add(f);
            }
            // geloeschte Metadaten entfernen
            List<String> gone = new ArrayList<>();
            for (java.util.Iterator<String> it = items.keys(); it.hasNext(); ) {
              String id = it.next();
              if (!present.contains(id)) gone.add(id);
            }
            for (String id : gone) items.remove(id);

            // neue/geaenderte parallel laden
            AtomicInteger n = new AtomicInteger();
            int total = changed.size();
            ExecutorService pool = Executors.newFixedThreadPool(4);
            List<Future<String[]>> jobs = new ArrayList<>();
            for (DriveApi.FileInfo f : changed) {
              jobs.add(
                  pool.submit(
                      () -> {
                        String json = src.read(f.id);
                        int k = n.incrementAndGet();
                        if (k % 10 == 0 || k == total) {
                          ui(() -> status.setText("Lade Angaben " + k + " von " + total + " …"));
                        }
                        return new String[] {f.id, f.modified, json};
                      }));
            }
            int failed = 0;
            for (Future<String[]> j : jobs) {
              try {
                String[] r = j.get();
                JSONObject i = new JSONObject();
                i.put("m", r[1]);
                i.put("j", r[2]);
                items.put(r[0], i);
              } catch (Exception e) {
                failed++;
              }
            }
            pool.shutdown();

            JSONObject out = new JSONObject();
            out.put("root", key);
            out.put("items", items);
            Store.writeText(cacheFile(), out.toString());

            Map<String, ArchiveIndex.Entry> fresh = new LinkedHashMap<>();
            for (java.util.Iterator<String> it = items.keys(); it.hasNext(); ) {
              String id = it.next();
              ArchiveIndex.Entry e =
                  ArchiveIndex.parse(id, items.optJSONObject(id).optString("j"));
              if (e != null) fresh.put(id, e);
            }
            // PDFs noch in Drive? (Metadaten bleiben sonst stehen, auch wenn die PDF geloescht ist)
            Map<String, String> missingNow = new java.util.HashMap<>();
            if (!fromNas) {
              try {
                missingNow = findMissing(new DriveApi(token), fresh.values());
              } catch (Exception e) {
                AppLog.e(this, "Archiv: Prüfung auf gelöschte PDFs fehlgeschlagen", e);
              }
            }
            final Map<String, String> goneFinal = missingNow;
            final int fail = failed;
            ui(
                () -> {
                  missing.clear();
                  missing.putAll(goneFinal);
                  entries.clear();
                  entries.putAll(fresh);
                  updateSpinners();
                  refresh();
                  done(
                      fail > 0
                          ? fail + " Einträge konnten nicht geladen werden (später erneut versuchen)."
                          : "");
                });
          } catch (DriveAuth.NeedsSignInException e) {
            ui(() -> done("Bitte in den Einstellungen erneut mit Google verbinden."));
          } catch (Exception e) {
            AppLog.e(this, "Archiv-Ansicht: Abgleich fehlgeschlagen", e);
            String msg = fromNas ? Nas.explain(e) : e.getMessage();
            ui(() -> done("Abgleich fehlgeschlagen: " + msg));
          } finally {
            if (nas != null) nas.close();
          }
        });
  }

  /**
   * Welche Eintraege verweisen auf eine PDF, die nicht mehr (oder nur im Papierkorb) in Drive liegt?
   * Zwei schnelle Listen (nur IDs); was in keiner auftaucht, wird einzeln nachgefragt. Gleicht auch
   * die Eintraege auf diesem Handy ab.
   */
  private Map<String, String> findMissing(DriveApi api, java.util.Collection<ArchiveIndex.Entry> list)
      throws Exception {
    Map<String, String> out = new java.util.HashMap<>();
    Set<String> live = api.pdfIds(false);
    Set<String> trash = api.pdfIds(true);
    int single = 0;
    for (ArchiveIndex.Entry e : list) {
      if (e.driveFileId.isEmpty() || live.contains(e.driveFileId)) continue;
      if (trash.contains(e.driveFileId)) {
        out.put(e.driveFileId, DriveApi.STATE_TRASHED);
      } else if (single++ < 50) {
        String st = api.fileState(e.driveFileId);
        if (!DriveApi.STATE_OK.equals(st)) out.put(e.driveFileId, st);
      }
    }
    for (DocRecord d : Store.all(this)) {
      if (!d.isUploaded() || d.driveFileId.isEmpty()) continue;
      String st = out.containsKey(d.driveFileId) ? out.get(d.driveFileId) : DriveApi.STATE_OK;
      if (!live.contains(d.driveFileId) && !out.containsKey(d.driveFileId)) continue; // nicht im Archiv
      if (!st.equals(d.driveMissing)) {
        d.driveMissing = st;
        Store.put(this, d);
      }
    }
    return out;
  }

  private void done(String message) {
    syncing = false;
    status.setText(message);
  }

  private void ui(Runnable r) {
    runOnUiThread(
        () -> {
          if (!isFinishing() && !isDestroyed()) r.run();
        });
  }

  // ---------------- Suche und Filter ----------------

  private void searchPdfText() {
    String term = search.getText().toString().trim();
    if (term.isEmpty()) return;
    if (token == null) {
      Ui.toast(this, "Erst nach dem Abgleich mit Google Drive möglich.");
      return;
    }
    status.setText("Suche im PDF-Text …");
    io.execute(
        () -> {
          try {
            List<DriveApi.FileInfo> hits = new DriveApi(token).searchPdfText(term);
            Set<String> set = new HashSet<>();
            for (DriveApi.FileInfo f : hits) {
              set.add(f.id);
              set.add("name:" + f.name);
            }
            ui(
                () -> {
                  if (!term.equals(search.getText().toString().trim())) return;
                  filter.textHits = set;
                  refresh();
                  status.setText(
                      "Auch im PDF-Text gesucht (Volltextsuche von Google Drive).");
                });
          } catch (Exception e) {
            ui(() -> status.setText("Volltextsuche fehlgeschlagen: " + e.getMessage()));
          }
        });
  }

  private void readSpinners() {
    filter.profile = selected(profileSpinner);
    filter.category = selected(categorySpinner);
    filter.type = selected(typeSpinner);
    filter.year = selected(yearSpinner);
    String key = STATUS_KEYS[Math.max(0, statusSpinner.getSelectedItemPosition())];
    onlyMissing = "fehlt".equals(key);
    filter.status = onlyMissing ? "" : key;
  }

  private static String selected(Spinner s) {
    return s.getSelectedItemPosition() <= 0 ? "" : String.valueOf(s.getSelectedItem());
  }

  private void updateSpinners() {
    fill(profileSpinner, "Alle Profile", ArchiveIndex.values(entries.values(), "profile"));
    profileSpinner.setVisibility(
        ArchiveIndex.values(entries.values(), "profile").size() > 1 ? View.VISIBLE : View.GONE);
    fill(categorySpinner, "Alle Kategorien", ArchiveIndex.values(entries.values(), "category"));
    fill(typeSpinner, "Alle Typen", ArchiveIndex.values(entries.values(), "type"));
    fill(yearSpinner, "Alle Jahre", ArchiveIndex.values(entries.values(), "year"));
    readSpinners();
  }

  /** Liste neu fuellen, Auswahl moeglichst behalten. */
  private void fill(Spinner s, String all, List<String> values) {
    String current = selected(s);
    List<String> items = new ArrayList<>();
    items.add(all);
    items.addAll(values);
    int sel = Math.max(0, items.indexOf(current));
    android.widget.ArrayAdapter<String> a =
        new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
    a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    AdapterView.OnItemSelectedListener l = s.getOnItemSelectedListener();
    s.setOnItemSelectedListener(null);
    s.setAdapter(a);
    s.setSelection(sel, false);
    s.setOnItemSelectedListener(l);
  }

  private void refresh() {
    filter.text = search.getText().toString();
    shown = ArchiveIndex.filter(entries.values(), filter);
    if (onlyMissing) {
      List<ArchiveIndex.Entry> m = new ArrayList<>();
      for (ArchiveIndex.Entry e : shown) if (missing.containsKey(e.driveFileId)) m.add(e);
      shown = m;
    }
    adapter.notifyDataSetChanged();
    StringBuilder sb = new StringBuilder();
    sb.append(shown.size()).append(shown.size() == 1 ? " Dokument" : " Dokumente");
    if (shown.size() != entries.size()) sb.append(" von ").append(entries.size());
    int miss = 0;
    for (ArchiveIndex.Entry e : entries.values()) if (missing.containsKey(e.driveFileId)) miss++;
    if (miss > 0 && !onlyMissing) sb.append(" · ⚠ ").append(miss).append(" nicht mehr in Drive");
    ArchiveIndex.Sum sum = ArchiveIndex.sum(shown);
    if (sum.count > 0) {
      sb.append(" · Summe ")
          .append(ArchiveIndex.formatEuro(sum.total))
          .append(" (")
          .append(sum.count)
          .append(" mit Betrag)");
    }
    summary.setText(sb.toString());
  }

  // ---------------- Aktionen ----------------

  private void open(ArchiveIndex.Entry e) {
    Settings st = new Settings(this);
    if (!e.driveFileId.isEmpty() && st.useDrive()) {
      fromDrive(e);
    } else if (st.useNas() && st.nasConfigured() && !e.file.isEmpty()) {
      fromNasFile(e, false);
    } else {
      // z. B. von der NAS-Version abgelegt: in Drive nach dem Dateinamen suchen
      view("https://drive.google.com/drive/search?q=" + Uri.encode(e.file));
    }
  }

  private void view(String url) {
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    } catch (Exception ex) {
      Ui.toast(this, "Keine App zum Öffnen gefunden.");
    }
  }

  /**
   * Angaben eines abgelegten Dokuments aendern. Gibt es das Dokument noch auf diesem Handy, wird
   * dieses bearbeitet, sonst wird es aus dem Archiv-Eintrag angelegt. Beim Speichern verschiebt und
   * benennt die App die Datei passend um.
   */
  private void editEntry(ArchiveIndex.Entry e) {
    if (e.id.isEmpty()) {
      Ui.toast(this, "Dieses Dokument hat keine PaperOtter-Kennung und kann nicht bearbeitet werden.");
      return;
    }
    DocRecord d = Store.get(this, e.id);
    if (d == null) {
      d = DocRecord.fromEntry(e, fromNas);
      Store.put(this, d);
    } else if (DocRecord.UPLOADING.equals(d.status)) {
      Ui.toast(this, "Wird gerade übertragen – bitte gleich noch einmal.");
      return;
    }
    Intent i = new Intent(this, ReviewActivity.class);
    i.putExtra(ReviewActivity.EXTRA_EDIT_ID, d.id);
    startActivity(i);
  }

  /** PDF aus Google Drive holen und im eigenen Viewer anzeigen. */
  private void fromDrive(ArchiveIndex.Entry e) {
    status.setText("Lade aus Google Drive …");
    io.execute(
        () -> {
          File dir = new File(getCacheDir(), "share");
          dir.mkdirs();
          String name = e.file.isEmpty() ? e.driveFileId + ".pdf" : safe(e.file);
          File dest = new File(dir, name);
          try {
            DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
            api.downloadFile(e.driveFileId, dest);
            ui(
                () -> {
                  status.setText("");
                  PdfViewerActivity.show(this, dest, e.title(), e.driveFileId);
                });
          } catch (Exception ex) {
            AppLog.e(this, "PDF aus Drive nicht geladen", ex);
            ui(() -> status.setText("Aus Drive nicht geladen: " + ex.getMessage()));
          }
        });
  }

  /** PDF vom NAS holen und anzeigen bzw. teilen. */
  private void fromNasFile(ArchiveIndex.Entry e, boolean share) {
    status.setText("Lade vom NAS …");
    io.execute(
        () -> {
          File dir = new File(getCacheDir(), "share");
          dir.mkdirs();
          File dest = new File(dir, e.file);
          try (Nas n = new Nas(new Settings(this))) {
            String rel = e.folder.isEmpty() ? e.file : e.folder + "/" + e.file;
            n.download(rel, dest);
            ui(
                () -> {
                  status.setText("");
                  if (!share) {
                    PdfViewerActivity.show(this, dest, e.title(), e.driveFileId);
                    return;
                  }
                  Uri uri =
                      androidx.core.content.FileProvider.getUriForFile(
                          this, getPackageName() + ".files", dest);
                  Intent i;
                  if (share) {
                    i = new Intent(Intent.ACTION_SEND);
                    i.setType("application/pdf");
                    i.putExtra(Intent.EXTRA_STREAM, uri);
                    i = Intent.createChooser(i, "PDF teilen");
                  } else {
                    i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(uri, "application/pdf");
                  }
                  i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                  try {
                    startActivity(i);
                  } catch (Exception ex) {
                    Ui.toast(this, "Keine App zum Anzeigen von PDFs gefunden.");
                  }
                });
          } catch (Exception ex) {
            AppLog.e(this, "PDF vom NAS nicht geladen", ex);
            ui(() -> status.setText("Vom NAS nicht geladen: " + Nas.explain(ex)));
          }
        });
  }

  private void menu(ArchiveIndex.Entry e) {
    List<String> labels = new ArrayList<>();
    List<Runnable> actions = new ArrayList<>();
    Settings st = new Settings(this);
    String miss = missing.get(e.driveFileId);
    boolean inDrive = !e.driveFileId.isEmpty() && st.useDrive() && miss == null;
    if (DriveApi.STATE_TRASHED.equals(miss)) {
      labels.add("Aus dem Drive-Papierkorb zurückholen");
      actions.add(() -> restoreEntry(e));
    }
    if (miss != null) {
      labels.add("Eintrag aus dem Archiv entfernen");
      actions.add(() -> confirmRemoveEntry(e, miss));
    }
    if (miss == null) {
      labels.add("Öffnen");
      actions.add(() -> open(e));
    }
    if (inDrive) {
      labels.add("In Google Drive öffnen");
      actions.add(() -> view("https://drive.google.com/file/d/" + e.driveFileId + "/view"));
    }
    if (st.useNas() && st.nasConfigured() && !e.file.isEmpty()) {
      if (inDrive) {
        labels.add("Vom NAS öffnen");
        actions.add(() -> fromNasFile(e, false));
      }
      labels.add("PDF teilen");
      actions.add(() -> fromNasFile(e, true));
    }
    if (inDrive && !e.driveFolderId.isEmpty()) {
      labels.add("Ordner in Drive öffnen");
      actions.add(
          () -> {
            try {
              startActivity(
                  new Intent(
                      Intent.ACTION_VIEW,
                      Uri.parse("https://drive.google.com/drive/folders/" + e.driveFolderId)));
            } catch (Exception ex) {
              Ui.toast(this, "Keine App zum Öffnen gefunden.");
            }
          });
    }
    if (inDrive) {
      labels.add("Drive-Link teilen");
      actions.add(
          () -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, e.file);
            i.putExtra(
                Intent.EXTRA_TEXT, "https://drive.google.com/file/d/" + e.driveFileId + "/view");
            startActivity(Intent.createChooser(i, "Link teilen"));
          });
    }
    labels.add("offen".equals(e.state) ? "Als bezahlt/erledigt markieren" : "Als offen markieren");
    actions.add(() -> setState(e, "offen".equals(e.state) ? DocRecord.STATE_DONE : DocRecord.STATE_OPEN));
    labels.add(e.tax ? "Nicht mehr steuerrelevant" : "Als steuerrelevant markieren");
    actions.add(() -> setTax(e, !e.tax));
    labels.add("Angaben bearbeiten");
    actions.add(() -> editEntry(e));
    labels.add("Alle Angaben anzeigen");
    actions.add(() -> details(e));
    AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(e.title());
    if (miss != null) {
      b.setMessage(
          DriveApi.STATE_TRASHED.equals(miss)
              ? "⚠ Die PDF liegt im Papierkorb von Google Drive."
              : "⚠ Die PDF wurde in Google Drive gelöscht. Nur die Angaben sind noch da.");
      // Mit Nachricht zeigt der Dialog keine Liste: Auswahl als Knoepfe
      b.setPositiveButton(labels.get(0), (d, w) -> actions.get(0).run());
      if (DriveApi.STATE_TRASHED.equals(miss)) {
        b.setNeutralButton(labels.get(1), (d, w) -> actions.get(1).run());
      }
      b.setNegativeButton("Schließen", null);
    } else {
      b.setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run());
    }
    b.show();
  }

  /** PDF eines Archiv-Eintrags aus dem Drive-Papierkorb zurueckholen. */
  private void restoreEntry(ArchiveIndex.Entry e) {
    status.setText("Hole aus dem Papierkorb …");
    io.execute(
        () -> {
          try {
            new DriveApi(DriveAuth.tokenBlocking(this)).untrash(e.driveFileId);
            for (DocRecord d : Store.all(this)) {
              if (e.driveFileId.equals(d.driveFileId) && !d.driveMissing.isEmpty()) {
                d.driveMissing = "";
                Store.put(this, d);
              }
            }
            ui(
                () -> {
                  missing.remove(e.driveFileId);
                  refresh();
                  status.setText("Wieder in Google Drive: " + e.file);
                });
          } catch (Exception ex) {
            AppLog.e(this, "Zurückholen fehlgeschlagen", ex);
            ui(() -> status.setText("Zurückholen fehlgeschlagen: " + ex.getMessage()));
          }
        });
  }

  /** Metadaten eines verschwundenen Dokuments in den Papierkorb, Eintrag (auch lokal) entfernen. */
  private void confirmRemoveEntry(ArchiveIndex.Entry e, String miss) {
    new AlertDialog.Builder(this)
        .setTitle("Eintrag entfernen?")
        .setMessage(
            "„" + e.title() + "“ verschwindet aus dem Archiv und aus PaperOtter."
                + (DriveApi.STATE_TRASHED.equals(miss)
                    ? " Die PDF bleibt im Drive-Papierkorb, bis Google sie nach 30 Tagen löscht."
                    : ""))
        .setPositiveButton(
            "Entfernen",
            (dlg, w) -> {
              status.setText("Entferne …");
              io.execute(
                  () -> {
                    try {
                      new DriveApi(DriveAuth.tokenBlocking(this)).trash(e.metaFileId);
                      if (!e.id.isEmpty() && Store.get(this, e.id) != null) Store.remove(this, e.id);
                      AppLog.i(this, "Archiv-Eintrag entfernt: " + e.file);
                      ui(
                          () -> {
                            entries.remove(e.metaFileId);
                            missing.remove(e.driveFileId);
                            updateSpinners();
                            refresh();
                            status.setText("Eintrag entfernt");
                          });
                    } catch (Exception ex) {
                      AppLog.e(this, "Archiv-Eintrag nicht entfernt", ex);
                      ui(() -> status.setText("Entfernen fehlgeschlagen: " + ex.getMessage()));
                    }
                  });
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  // ---------------- Steuer-Paket ----------------

  /** Jahr waehlen, dann ZIP mit allen steuerrelevanten PDFs und einer Excel-Liste erstellen. */
  private void taxExport() {
    java.util.TreeSet<String> years = new java.util.TreeSet<>(java.util.Collections.reverseOrder());
    for (ArchiveIndex.Entry e : entries.values()) if (e.tax && !e.year().isEmpty()) years.add(e.year());
    for (DocRecord d : Store.all(this)) if (d.tax && d.date.length() >= 4) years.add(d.date.substring(0, 4));
    if (years.isEmpty()) {
      new AlertDialog.Builder(this)
          .setTitle("Steuer-Paket")
          .setMessage(
              "Noch keine Dokumente als steuerrelevant markiert. Das geht beim Prüfen (Schalter"
                  + " „Steuerrelevant“), im Dokument-Menü oder hier per langem Druck.")
          .setPositiveButton("OK", null)
          .show();
      return;
    }
    String[] ys = years.toArray(new String[0]);
    new AlertDialog.Builder(this)
        .setTitle("Steuer-Paket für welches Jahr?")
        .setItems(ys, (d, which) -> runTaxExport(ys[which]))
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private static String csv(String s) {
    String v = s == null ? "" : s.replace("\"", "\"\"").replace('\n', ' ');
    return "\"" + v + "\"";
  }

  private void runTaxExport(String year) {
    status.setText("Steuer-Paket " + year + " wird erstellt …");
    io.execute(
        () -> {
          Settings s = new Settings(this);
          File dir = new File(getCacheDir(), "share");
          dir.mkdirs();
          File zipFile = new File(dir, "Steuer-" + year + ".zip");
          int ok = 0;
          List<String> missing = new ArrayList<>();
          java.math.BigDecimal total = java.math.BigDecimal.ZERO;
          Nas nas = null;
          DriveApi api = null;
          try (java.util.zip.ZipOutputStream zip =
              new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zipFile))) {
            StringBuilder list = new StringBuilder("\uFEFF");
            list.append("Datum;Absender;Betreff;Kategorie;Dokumenttyp;Profil;Betrag;Datei\n");
            java.util.Set<String> names = new java.util.HashSet<>();
            java.util.Set<String> seenIds = new java.util.HashSet<>();
            List<ArchiveIndex.Entry> todo = new ArrayList<>();
            for (ArchiveIndex.Entry e : entries.values()) {
              if (e.tax && year.equals(e.year())) todo.add(e);
            }
            todo.sort((a, b) -> a.date.compareTo(b.date));
            // dazu: steuerrelevante Dokumente, die noch nur auf dem Handy liegen
            List<DocRecord> localOnly = new ArrayList<>();
            for (ArchiveIndex.Entry e : todo) seenIds.add(e.id);
            for (DocRecord d : Store.all(this)) {
              if (d.tax && d.date.startsWith(year) && !seenIds.contains(d.id) && new File(d.localPath).exists()) {
                localOnly.add(d);
              }
            }
            int n = 0;
            int all = todo.size() + localOnly.size();
            for (ArchiveIndex.Entry e : todo) {
              int k = ++n;
              ui(() -> status.setText("Steuer-Paket " + year + ": " + k + " von " + all + " …"));
              String inZip = uniqueName(names, "PDFs/" + safe(e.category) + "/" + safe(e.file.isEmpty() ? e.title() + ".pdf" : e.file));
              File tmp = File.createTempFile("steuer", ".pdf", dir);
              try {
                DocRecord local = Store.get(this, e.id);
                if (local != null && new File(local.localPath).exists()) {
                  java.nio.file.Files.copy(new File(local.localPath).toPath(), tmp.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else if (s.useDrive() && !e.driveFileId.isEmpty()) {
                  if (api == null) {
                    if (token == null) token = DriveAuth.tokenBlocking(this);
                    api = new DriveApi(token);
                  }
                  api.downloadFile(e.driveFileId, tmp);
                } else if (s.useNas() && s.nasConfigured() && !e.file.isEmpty()) {
                  if (nas == null) nas = new Nas(s);
                  nas.download(e.folder.isEmpty() ? e.file : e.folder + "/" + e.file, tmp);
                } else {
                  throw new java.io.IOException("keine Quelle");
                }
                addToZip(zip, inZip, tmp);
                ok++;
                list.append(String.join(";", csv(e.displayDate()), csv(e.sender), csv(e.subject), csv(e.category),
                        csv(e.type), csv(e.profile), csv(e.amount), csv(inZip))).append('\n');
                java.math.BigDecimal b = ArchiveIndex.parseAmount(e.amount);
                if (b != null) total = total.add(b);
              } catch (Exception ex) {
                AppLog.e(this, "Steuer-Paket: nicht geladen " + e.file, ex);
                missing.add(e.file.isEmpty() ? e.title() : e.file);
              } finally {
                tmp.delete();
              }
            }
            for (DocRecord d : localOnly) {
              ++n;
              String inZip = uniqueName(names, "PDFs/" + safe(d.category) + "/" + safe(d.fileName));
              addToZip(zip, inZip, new File(d.localPath));
              ok++;
              String date = d.date.length() == 10 ? d.date.substring(8, 10) + "." + d.date.substring(5, 7) + "." + d.date.substring(0, 4) : d.date;
              list.append(String.join(";", csv(date), csv(d.sender), csv(d.subject), csv(d.category),
                      csv(d.docType), csv(d.profile), csv(d.amount), csv(inZip))).append('\n');
              java.math.BigDecimal b = ArchiveIndex.parseAmount(d.amount);
              if (b != null) total = total.add(b);
            }
            list.append(";;;;;Summe;").append(csv(ArchiveIndex.formatEuro(total))).append(";\n");
            if (!missing.isEmpty()) {
              list.append("\n;Nicht enthalten (nicht ladbar):\n");
              for (String m : missing) list.append(";").append(csv(m)).append('\n');
            }
            zip.putNextEntry(new java.util.zip.ZipEntry("Übersicht " + year + ".csv"));
            zip.write(list.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
          } catch (Exception ex) {
            AppLog.e(this, "Steuer-Paket fehlgeschlagen", ex);
            String m = fromNas ? Nas.explain(ex) : ex.getMessage();
            ui(() -> status.setText("Steuer-Paket fehlgeschlagen: " + m));
            return;
          } finally {
            if (nas != null) nas.close();
          }
          final int count = ok;
          final int miss = missing.size();
          ui(
              () -> {
                status.setText(
                    "Steuer-Paket " + year + ": " + count + " Dokument(e)"
                        + (miss > 0 ? ", " + miss + " nicht ladbar (siehe Liste)" : ""));
                android.net.Uri uri =
                    androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", zipFile);
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("application/zip");
                i.putExtra(Intent.EXTRA_STREAM, uri);
                i.putExtra(Intent.EXTRA_SUBJECT, "Steuer-Paket " + year);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Steuer-Paket speichern oder senden"));
              });
        });
  }

  private static String safe(String s) {
    String t = ArchiveConfig.clean(s == null ? "" : s);
    return t.isEmpty() ? "Ohne" : t;
  }

  private static String uniqueName(java.util.Set<String> used, String name) {
    String n = name;
    String base = name.replaceFirst("(?i)\\.pdf$", "");
    for (int i = 2; used.contains(n.toLowerCase(java.util.Locale.ROOT)); i++) n = base + " (" + i + ").pdf";
    used.add(n.toLowerCase(java.util.Locale.ROOT));
    return n;
  }

  private static void addToZip(java.util.zip.ZipOutputStream zip, String name, File f) throws java.io.IOException {
    zip.putNextEntry(new java.util.zip.ZipEntry(name));
    try (java.io.InputStream in = new java.io.FileInputStream(f)) {
      byte[] buf = new byte[64 * 1024];
      int r;
      while ((r = in.read(buf)) > 0) zip.write(buf, 0, r);
    }
    zip.closeEntry();
  }

  /** Zwischengespeicherte Archiv-Eintraege (fuer die Doppel-Pruefung beim Speichern). */
  static List<ArchiveIndex.Entry> cachedEntries(android.content.Context ctx) {
    List<ArchiveIndex.Entry> out = new ArrayList<>();
    try {
      JSONObject c = Store.parseObject(Store.readText(new File(ctx.getFilesDir(), CACHE).getAbsolutePath()));
      JSONObject items = c.optJSONObject("items");
      if (items == null) return out;
      for (java.util.Iterator<String> it = items.keys(); it.hasNext(); ) {
        String id = it.next();
        JSONObject i = items.optJSONObject(id);
        if (i == null) continue;
        ArchiveIndex.Entry e = ArchiveIndex.parse(id, i.optString("j"));
        if (e != null) out.add(e);
      }
    } catch (Exception ignored) {
      // ohne Zwischenspeicher eben ohne Archiv-Vergleich
    }
    return out;
  }

  private void setState(ArchiveIndex.Entry e, String state) {
    patch(
        e,
        o -> {
          if (state.isEmpty()) o.remove("state");
          else o.put("state", state);
        },
        d -> d.state = state,
        DocRecord.STATE_DONE.equals(state) ? "Als erledigt markiert" : "Als offen markiert");
  }

  private void setTax(ArchiveIndex.Entry e, boolean tax) {
    patch(
        e,
        o -> {
          if (tax) o.put("tax", true);
          else o.remove("tax");
        },
        d -> d.tax = tax,
        tax ? "Als steuerrelevant markiert" : "Nicht mehr steuerrelevant");
  }

  private interface JsonEdit {
    void apply(JSONObject o) throws Exception;
  }

  /**
   * Metadaten-Datei eines Dokuments im Archiv aendern (frisch laden, aendern, zurueckschreiben).
   * Gibt es das Dokument auch auf diesem Handy, wird der Eintrag dort mit angepasst.
   */
  private void patch(
      ArchiveIndex.Entry e, JsonEdit edit, java.util.function.Consumer<DocRecord> local, String done) {
    status.setText("Speichere …");
    io.execute(
        () -> {
          try {
            Settings s = new Settings(this);
            String json;
            if (fromNas) {
              try (Nas n = new Nas(s)) {
                JSONObject o = Store.parseObject(n.readText(e.metaFileId));
                edit.apply(o);
                json = o.toString(2);
                n.writeText(e.metaFileId, json);
              }
            } else {
              if (token == null) token = DriveAuth.tokenBlocking(this);
              DriveApi api = new DriveApi(token);
              JSONObject o = Store.parseObject(api.downloadText(e.metaFileId));
              edit.apply(o);
              json = o.toString(2);
              api.updateText(e.metaFileId, json, "application/json");
            }
            DocRecord d = Store.get(this, e.id);
            if (d != null) {
              local.accept(d);
              Store.put(this, d);
            }
            ArchiveIndex.Entry fresh = ArchiveIndex.parse(e.metaFileId, json);
            // Zwischenspeicher anpassen
            JSONObject cache = Store.parseObject(Store.readText(cacheFile().getAbsolutePath()));
            JSONObject items = cache.optJSONObject("items");
            if (items != null && items.optJSONObject(e.metaFileId) != null) {
              items.optJSONObject(e.metaFileId).put("j", json).put("m", "");
              Store.writeText(cacheFile(), cache.toString());
            }
            ui(
                () -> {
                  if (fresh != null) entries.put(e.metaFileId, fresh);
                  refresh();
                  status.setText(done);
                });
          } catch (Exception ex) {
            AppLog.e(this, "Archiv-Eintrag nicht geändert", ex);
            ui(() -> status.setText("Nicht gespeichert: " + (fromNas ? Nas.explain(ex) : ex.getMessage())));
          }
        });
  }

  private void details(ArchiveIndex.Entry e) {
    StringBuilder sb = new StringBuilder();
    line(sb, "Datum", e.displayDate());
    line(sb, "Absender", e.sender);
    line(sb, "Betreff", e.subject);
    line(sb, "Dokumenttyp", e.type);
    line(sb, "Kategorie", e.category);
    line(sb, "Profil", e.profile);
    line(sb, "Betrag", e.amount);
    line(sb, "Kurs", e.course);
    line(sb, "Referenz", e.reference);
    line(sb, "Frist", e.due.length() == 10 ? e.due.substring(8, 10) + "." + e.due.substring(5, 7) + "." + e.due.substring(0, 4) : "");
    line(sb, "Stand", e.state);
    line(sb, "Steuerrelevant", e.tax ? "ja" : "");
    if (!e.extras.isEmpty()) sb.append(e.extras).append('\n');
    line(sb, "Seiten", e.pages > 0 ? String.valueOf(e.pages) : "");
    line(sb, "Ordner", e.folder);
    line(sb, "Datei", e.file);
    line(sb, "Abgelegt", e.saved.length() >= 10 ? e.saved.substring(0, 10) : e.saved);
    line(sb, "Dokument-ID", e.id);
    TextView tv = Ui.text(this, sb.toString().trim(), 14);
    tv.setTextIsSelectable(true);
    int p = Ui.dp(this, 20);
    tv.setPadding(p, p / 2, p, 0);
    new AlertDialog.Builder(this)
        .setTitle(e.title())
        .setView(tv)
        .setPositiveButton("Öffnen", (d, w) -> open(e))
        .setNegativeButton("Schließen", null)
        .show();
  }

  private static void line(StringBuilder sb, String label, String value) {
    if (value == null || value.isEmpty()) return;
    sb.append(label).append(": ").append(value).append('\n');
  }

  // ---------------- Liste ----------------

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
    public View getView(int position, View convert, ViewGroup parent) {
      LinearLayout row;
      TextView top;
      TextView title;
      TextView meta;
      if (convert instanceof LinearLayout && convert.getTag() instanceof TextView[]) {
        row = (LinearLayout) convert;
        TextView[] t = (TextView[]) convert.getTag();
        top = t[0];
        title = t[1];
        meta = t[2];
      } else {
        row = Ui.column(ArchiveActivity.this, 10);
        top = Ui.text(ArchiveActivity.this, "", 13);
        top.setTextColor(Ui.secondaryText(ArchiveActivity.this));
        title = Ui.text(ArchiveActivity.this, "", 16);
        title.setTextColor(Ui.primaryText(ArchiveActivity.this));
        meta = Ui.text(ArchiveActivity.this, "", 13);
        meta.setTextColor(Ui.secondaryText(ArchiveActivity.this));
        row.addView(top);
        row.addView(title);
        row.addView(meta);
        row.setTag(new TextView[] {top, title, meta});
      }
      ArchiveIndex.Entry e = shown.get(position);
      top.setText(join(" · ", e.displayDate(), e.sender));
      title.setText(e.title());
      String due =
          e.due.length() == 10 && "offen".equals(e.state)
              ? "Frist " + e.due.substring(8, 10) + "." + e.due.substring(5, 7) + "."
              : "";
      String miss = missing.get(e.driveFileId);
      String warn =
          miss == null ? "" : DriveApi.STATE_TRASHED.equals(miss) ? "⚠ Im Drive-Papierkorb" : "⚠ In Drive gelöscht";
      meta.setText(join(" · ", warn, e.type, e.category, e.profile, e.amount, e.state, due, e.tax ? "Steuer" : ""));
      meta.setTextColor(
          miss != null ? Ui.error(ArchiveActivity.this) : Ui.secondaryText(ArchiveActivity.this));
      return row;
    }
  }

  private static String join(String sep, String... parts) {
    StringBuilder sb = new StringBuilder();
    for (String p : parts) {
      if (p == null || p.isEmpty()) continue;
      if (sb.length() > 0) sb.append(sep);
      sb.append(p);
    }
    return sb.toString();
  }
}
