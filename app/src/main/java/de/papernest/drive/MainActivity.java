package de.papernest.drive;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.work.WorkManager;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Startseite: Scannen, Importieren, Status der Uebertragung und Liste der Dokumente. */
public class MainActivity extends AppCompatActivity {

  public static final String ACTION_SCAN = "de.papernest.drive.SCAN";

  private final ActivityResultLauncher<String> notifyPermission =
      registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {});

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Handler handler = new Handler(Looper.getMainLooper());
  private Settings settings;

  private TextView head;
  private TextView driveStatus;
  private TextView pendingStatus;
  private TextView dueStatus;
  private MaterialButton syncButton;
  private MaterialButton connectButton;
  private LinearLayout list;
  private LinearLayout inboxCard;
  private TextView inboxText;
  private boolean inboxChecking;
  private String lastSignature;

  private final ActivityResultLauncher<String[]> importLauncher =
      registerForActivityResult(
          new ActivityResultContracts.OpenMultipleDocuments(), this::handleImport);

  private final Runnable ticker =
      new Runnable() {
        @Override
        public void run() {
          refresh();
          handler.postDelayed(this, 3000);
        }
      };

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    settings = new Settings(this);
    setTitle("PaperOtter");
    showLogo();
    buildUi();
    WorkManager.getInstance(this)
        .getWorkInfosForUniqueWorkLiveData(UploadWorker.UNIQUE_NAME)
        .observe(this, infos -> refresh());
    handleShareIntent(getIntent());
    askNotificationPermissionOnce();
  }

  /** Logo statt Text in der Titelleiste (weisse Schrift, passt auf hell und dunkel). */
  private void showLogo() {
    androidx.appcompat.app.ActionBar ab = getSupportActionBar();
    if (ab == null) return;
    android.widget.ImageView logo = new android.widget.ImageView(this);
    logo.setImageResource(R.drawable.logo_header);
    logo.setContentDescription("PaperOtter");
    logo.setScaleType(android.widget.ImageView.ScaleType.FIT_START);
    android.graphics.drawable.Drawable d = logo.getDrawable();
    int h = Ui.dp(this, 40);
    int w =
        d != null && d.getIntrinsicHeight() > 0
            ? Math.round((float) h * d.getIntrinsicWidth() / d.getIntrinsicHeight())
            : Ui.dp(this, 150);
    ab.setCustomView(
        logo,
        new androidx.appcompat.app.ActionBar.LayoutParams(
            w, h, android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL));
    ab.setDisplayShowCustomEnabled(true);
    ab.setDisplayShowTitleEnabled(false);
  }

  /** Android 13+: einmal nach der Erlaubnis fuer Benachrichtigungen fragen. */
  private void askNotificationPermissionOnce() {
    if (android.os.Build.VERSION.SDK_INT < 33) return;
    android.content.SharedPreferences sp = getSharedPreferences("ui", MODE_PRIVATE);
    if (sp.getBoolean("askedNotify", false)) return;
    sp.edit().putBoolean("askedNotify", true).apply();
    notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    handleShareIntent(intent);
  }

  @Override
  protected void onResume() {
    super.onResume();
    refresh();
    if (settings.autoUpload() && settings.driveConnected() && Store.countPending(this) > 0) {
      UploadWorker.enqueue(this);
    }
    handler.postDelayed(ticker, 3000);
    checkInbox();
  }

  /** Eingangsordner in Drive pruefen (hoechstens alle 3 Minuten). */
  private void checkInbox() {
    if (inboxChecking || !settings.useDrive() || !settings.driveConnected()) return;
    boolean inboxDue = System.currentTimeMillis() - DriveInbox.lastCheck(this) >= 3 * 60_000L;
    boolean filesDue = DriveCheck.due(this);
    if (!inboxDue && !filesDue) return;
    inboxChecking = true;
    io.execute(
        () -> {
          try {
            DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
            if (inboxDue) {
              String root = new DriveArchive(this, settings, api).root();
              DriveInbox.remember(this, DriveInbox.countInbox(this, api, root));
            }
            // abgelegte Dateien noch in Drive? (geloescht / im Papierkorb)
            if (filesDue) DriveCheck.run(this, api);
          } catch (Exception e) {
            // still: ohne Verbindung/Anmeldung einfach nichts anzeigen
            AppLog.i(this, "Eingang/Ablage nicht geprüft: " + e.getMessage());
          }
          runOnUiThread(
              () -> {
                inboxChecking = false;
                if (!isFinishing() && !isDestroyed()) refresh();
              });
        });
  }

  @Override
  protected void onPause() {
    super.onPause();
    handler.removeCallbacks(ticker);
  }

  // ------------------------------------------------------------------ Oberflaeche

  private void buildUi() {
    ScrollView scroll = new ScrollView(this);
    LinearLayout col = Ui.column(this, 16);
    scroll.addView(col);

    LinearLayout card = Ui.card(this, Ui.cardBackground(this));
    head = Ui.text(this, "Google Drive", 13);
    head.setTypeface(Typeface.DEFAULT_BOLD);
    head.setTextColor(Ui.accent(this));
    card.addView(head);
    driveStatus = Ui.text(this, "", 15);
    driveStatus.setTextColor(Ui.primaryText(this));
    card.addView(driveStatus);
    pendingStatus = Ui.text(this, "", 14);
    pendingStatus.setTextColor(Ui.secondaryText(this));
    card.addView(pendingStatus);
    dueStatus = Ui.text(this, "", 14);
    dueStatus.setVisibility(View.GONE);
    card.addView(dueStatus);
    LinearLayout cardButtons = Ui.row(this);
    syncButton = Ui.button(this, "Jetzt übertragen", v -> syncNow());
    connectButton =
        Ui.button(this, "Mit Google Drive verbinden", v -> SettingsActivity.open(this, SettingsActivity.SECTION_ACCOUNTS));
    cardButtons.addView(syncButton, Ui.weight(1));
    cardButtons.addView(connectButton, Ui.weight(1));
    card.addView(cardButtons);
    col.addView(card, Ui.margins(this, 0, 12));

    // Briefkasten: neue PDFs im Eingangsordner in Drive
    inboxCard = Ui.card(this, Ui.cardBackground(this));
    inboxText = Ui.text(this, "", 15);
    inboxText.setTextColor(Ui.primaryText(this));
    inboxCard.addView(inboxText);
    inboxCard.addView(
        Ui.button(this, "Ansehen und einsortieren", v -> DriveFilesActivity.open(this, DriveFilesActivity.MODE_INBOX)),
        Ui.margins(this, 8, 0));
    inboxCard.setVisibility(View.GONE);
    col.addView(inboxCard, Ui.margins(this, 0, 12));

    MaterialButton scan = Ui.button(this, "Scannen", v -> startActivity(new Intent(this, ScanActivity.class)));
    scan.setTextSize(18);
    scan.setMinHeight(Ui.dp(this, 64));
    col.addView(scan, Ui.margins(this, 4, 4));
    MaterialButton imp =
        Ui.outlineButton(this, "Importieren (Bild oder PDF)", v -> importLauncher.launch(new String[] {"image/*", "application/pdf"}));
    col.addView(imp, Ui.margins(this, 0, 8));

    list = Ui.column(this, 0);
    col.addView(list);

    setContentView(NavBar.wrap(this, scroll, NavBar.START));
  }

  private void refresh() {
    head.setText(settings.targetName());
    if (!settings.useDrive()) {
      // nur NAS
      String err = settings.lastNasError();
      driveStatus.setText(
          !settings.nasConfigured()
              ? "NAS noch nicht eingerichtet. Scans werden bis dahin auf dem Handy gesammelt."
              : "NAS: smb://" + settings.nasHost() + "/" + settings.nasShare()
                  + (err.isEmpty() ? "" : "\nLetzter Versuch: " + err));
      connectButton.setText("NAS einrichten");
      connectButton.setVisibility(settings.nasConfigured() ? View.GONE : View.VISIBLE);
    } else if (settings.driveConnected()) {
      String nasLine = "";
      if (settings.useNas()) {
        String err = settings.lastNasError();
        nasLine =
            settings.nasConfigured()
                ? "\nNAS: smb://" + settings.nasHost() + "/" + settings.nasShare()
                    + (err.isEmpty() ? "" : " (" + err + ")")
                : "\nNAS noch nicht eingerichtet";
      }
      // kurz: Konto und Einzelheiten stehen in den Einstellungen
      driveStatus.setText(settings.rootFolderName() + nasLine);
      connectButton.setVisibility(View.GONE);
    } else {
      connectButton.setText("Mit Google Drive verbinden");
      String err = settings.lastAuthError();
      driveStatus.setText(
          "Nicht verbunden. Scans werden bis dahin auf dem Handy gesammelt."
              + (err.isEmpty() ? "" : "\nLetzter Anmeldeversuch: " + err));
      connectButton.setVisibility(View.VISIBLE);
    }

    int inbox = settings.useDrive() && settings.driveConnected() ? DriveInbox.lastCount(this) : -1;
    if (inbox > 0) {
      inboxText.setText(
          "📥 Eingang: " + inbox + (inbox == 1 ? " neues PDF" : " neue PDFs") + " in Google Drive");
      inboxCard.setVisibility(View.VISIBLE);
    } else {
      inboxCard.setVisibility(View.GONE);
    }

    List<DocRecord> docs = Store.all(this);
    int pending = 0;
    int missing = 0;
    long lastUpload = 0;
    for (DocRecord d : docs) {
      if (!d.isUploaded()) pending++;
      if (d.isMissingInDrive()) missing++;
      lastUpload = Math.max(lastUpload, d.uploadedAt);
    }
    String last =
        lastUpload > 0
            ? "Letzter Upload: " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(new Date(lastUpload))
            : "Noch nichts übertragen";
    if (docs.isEmpty()) {
      pendingStatus.setText("Noch keine Dokumente");
    } else if (pending == 0) {
      pendingStatus.setText("Alles übertragen · " + last);
    } else {
      pendingStatus.setText(pending + " Dokument(e) warten auf Übertragung · " + last);
    }
    if (missing > 0) {
      pendingStatus.append(
          "\n⚠ " + (missing == 1 ? "1 Dokument ist" : missing + " Dokumente sind")
              + " nicht mehr in Google Drive (Eintrag antippen)");
    }
    // Offene Fristen stehen jetzt unter "Zu erledigen" in der Liste
    dueStatus.setVisibility(View.GONE);

    // Nur zeigen, was gerade sinnvoll ist (ausgegraute Knoepfe waren kaum lesbar)
    syncButton.setVisibility(pending > 0 && settings.driveConnected() ? View.VISIBLE : View.GONE);

    // Liste nur neu aufbauen, wenn sich etwas geaendert hat (sonst springt die Ansicht)
    StringBuilder sig = new StringBuilder();
    for (DocRecord d : docs) sig.append(d.id).append(d.status).append(d.message).append(d.fileName).append(d.category).append(d.profile).append(d.state).append(d.due).append(d.tax).append(d.driveMissing).append(d.duplicateOf);
    if (sig.toString().equals(lastSignature)) return;
    lastSignature = sig.toString();

    list.removeAllViews();
    if (docs.isEmpty()) {
      list.addView(Ui.title(this, "Dokumente"));
      TextView empty = Ui.text(this, "Noch keine Dokumente. Tippe auf Scannen.", 14);
      empty.setTextColor(Ui.secondaryText(this));
      list.addView(empty);
      return;
    }
    // Oben, was zu tun ist; darunter nur die zuletzt abgelegten, der Rest steht im Archiv
    List<DocRecord> todo = new ArrayList<>();
    List<DocRecord> recent = new ArrayList<>();
    for (DocRecord d : docs) {
      if (needsAttention(d)) todo.add(d);
      else recent.add(d);
    }
    todo.sort(
        (a, b) -> {
          int pa = attentionRank(a);
          int pb = attentionRank(b);
          if (pa != pb) return Integer.compare(pa, pb);
          if (pa == 3) return a.due.compareTo(b.due); // Fristen: naechste zuerst
          return Long.compare(b.created, a.created);
        });
    recent.sort((a, b) -> Long.compare(Math.max(b.uploadedAt, b.created), Math.max(a.uploadedAt, a.created)));

    list.addView(Ui.title(this, todo.isEmpty() ? "Zu erledigen" : "Zu erledigen (" + todo.size() + ")"));
    if (todo.isEmpty()) {
      TextView none = Ui.text(this, "✓ Nichts zu erledigen", 14);
      none.setTextColor(Ui.secondaryText(this));
      none.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
      list.addView(none);
    }
    for (DocRecord d : todo) list.addView(row(d));

    if (!recent.isEmpty()) {
      list.addView(Ui.title(this, "Zuletzt abgelegt"));
      int shown = 0;
      for (DocRecord d : recent) {
        if (shown++ >= RECENT) break;
        list.addView(row(d));
      }
    }
    list.addView(
        Ui.outlineButton(this, "Alle Dokumente im Archiv ›", v -> NavBar.go(this, NavBar.START, NavBar.ARCHIVE)),
        Ui.margins(this, 8, 16));
  }

  /** So viele abgelegte Dokumente zeigt die Startseite; alle anderen stehen im Archiv. */
  private static final int RECENT = 10;

  /** Muss man sich um das Dokument kuemmern? (noch nicht abgelegt, Problem, offene Frist) */
  private static boolean needsAttention(DocRecord d) {
    return !d.isUploaded() || d.isMissingInDrive() || d.hasOpenDue();
  }

  /** Reihenfolge in "Zu erledigen": Probleme, dann wartende, dann Fristen. */
  private static int attentionRank(DocRecord d) {
    if (d.isMissingInDrive() || DocRecord.ERROR.equals(d.status)) return 0;
    if (!d.isUploaded() && !d.duplicateOf.isEmpty()) return 0;
    if (!d.isUploaded()) return 1;
    return 3;
  }

  private View row(DocRecord d) {
    LinearLayout r = Ui.column(this, 10);
    r.setBackgroundResource(android.R.drawable.list_selector_background);
    TextView name = Ui.text(this, d.fileName, 15);
    name.setTypeface(Typeface.DEFAULT_BOLD);
    r.addView(name);
    TextView detail =
        Ui.text(this, d.profile + " · " + d.category + (d.pages > 0 ? " · " + d.pages + " S." : ""), 13);
    detail.setTextColor(Ui.secondaryText(this));
    r.addView(detail);
    TextView st = Ui.text(this, d.statusLabel(), 13);
    st.setTextColor(
        d.isMissingInDrive() ? Ui.error(this)
            : !d.duplicateOf.isEmpty() ? Ui.warning(this)
            : DocRecord.DONE.equals(d.status) ? Ui.accent(this) : DocRecord.ERROR.equals(d.status) ? Ui.error(this) : Ui.warning(this));
    r.addView(st);
    String stateLine = d.stateLabel();
    if (!stateLine.isEmpty()) {
      TextView sl = Ui.text(this, stateLine, 13);
      boolean overdue = d.hasOpenDue() && d.due.compareTo(java.time.LocalDate.now().toString()) < 0;
      sl.setTextColor(overdue ? Ui.error(this) : d.hasOpenDue() ? Ui.warning(this) : Ui.secondaryText(this));
      r.addView(sl);
    }
    r.setOnClickListener(v -> docMenu(d));
    return r;
  }

  // ------------------------------------------------------------------ Aktionen

  private void syncNow() {
    if (!settings.driveConnected()) {
      SettingsActivity.open(this, SettingsActivity.SECTION_ACCOUNTS);
      return;
    }
    io.execute(
        () -> {
          boolean started = UploadWorker.startNow(this);
          runOnUiThread(() -> Ui.toast(this, started ? "Übertragung gestartet" : "Übertragung läuft bereits"));
        });
  }

  /**
   * Menue eines Dokuments, gruppiert: oben Oeffnen/Teilen/Bearbeiten als Knoepfe, darunter nur, was
   * gerade wichtig ist (Probleme, Uebertragen), dann "Stand & Frist …" und "Mehr …".
   */
  private void docMenu(DocRecord d) {
    File local = new File(d.localPath);
    boolean trashed = d.isMissingInDrive() && DriveApi.STATE_TRASHED.equals(d.driveMissing);
    boolean gone = d.isMissingInDrive() && !trashed;
    boolean busy = DocRecord.UPLOADING.equals(d.status) || DocRecord.HOLD.equals(d.status);
    boolean inDrive = !d.driveFileId.isEmpty() && !gone;

    String info =
        "Ablage: "
            + (d.driveFolderPath.isEmpty() ? d.profile + " / " + d.category : d.driveFolderPath)
            + "\nDatum: "
            + d.date
            + (d.sender.isEmpty() ? "" : "\nAbsender: " + d.sender)
            + (d.amount.isEmpty() ? "" : "\nBetrag: " + d.amount)
            + (d.stateLabel().isEmpty() ? "" : "\nStand: " + d.stateLabel())
            + "\nStatus: " + d.statusLabel().replace("⚠ ", "")
            + (trashed
                ? "\n\n⚠ Die Datei liegt im Papierkorb von Google Drive. Dort wird sie nach 30 Tagen endgültig gelöscht."
                : "")
            + (gone
                ? "\n\n⚠ Die Datei wurde in Google Drive gelöscht."
                    + (local.exists() ? " Auf dem Handy gibt es noch eine Kopie." : " Auf dem Handy gibt es keine Kopie mehr.")
                : "")
            + (!d.duplicateOf.isEmpty() && !d.isUploaded()
                ? "\n\n⚠ Genau diese Datei liegt schon im Zielordner. Deshalb wurde sie nicht noch einmal abgelegt."
                : "");

    LinearLayout box = Ui.column(this, 20);
    box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
    TextView infoView = Ui.text(this, info, 14);
    infoView.setTextColor(Ui.secondaryText(this));
    box.addView(infoView);

    AlertDialog[] dlg = new AlertDialog[1];
    java.util.function.Function<Runnable, Runnable> closeThen =
        r -> () -> {
          if (dlg[0] != null) dlg[0].dismiss();
          r.run();
        };

    // Knoepfe: Oeffnen, Teilen, Bearbeiten
    LinearLayout quick = Ui.row(this);
    Runnable open = null;
    if (local.exists()) open = () -> PdfViewerActivity.show(this, local, d.fileName, d.driveFileId);
    else if (inDrive) open = () -> openUrl("https://drive.google.com/file/d/" + d.driveFileId + "/view");
    if (open != null) addQuick(quick, "Öffnen", closeThen.apply(open));
    if (local.exists()) addQuick(quick, "Teilen", closeThen.apply(() -> sharePdf(local, d.fileName)));
    if (!busy && !d.isMissingInDrive()) {
      // auch nach dem Ablegen: Ordner, Name usw. aendern (Datei wird dann verschoben)
      addQuick(
          quick,
          "Bearbeiten",
          closeThen.apply(
              () -> {
                Intent i = new Intent(this, ReviewActivity.class);
                i.putExtra(ReviewActivity.EXTRA_EDIT_ID, d.id);
                startActivity(i);
              }));
    }
    if (quick.getChildCount() > 0) box.addView(quick, Ui.margins(this, 12, 4));

    // Probleme zuerst
    if (trashed) {
      box.addView(menuRow("Aus dem Drive-Papierkorb zurückholen", true, closeThen.apply(() -> restoreFromTrash(d))));
    }
    if (gone && local.exists()) {
      box.addView(menuRow("Erneut in Google Drive ablegen", true, closeThen.apply(() -> uploadAgain(d))));
    }
    if (d.isMissingInDrive()) {
      box.addView(menuRow("Eintrag entfernen (auch aus dem Archiv)", true, closeThen.apply(() -> confirmRemoveMissing(d))));
    }
    if (!d.duplicateOf.isEmpty() && !d.isUploaded()) {
      box.addView(
          menuRow(
              "Vorhandene Datei in Drive ansehen",
              true,
              closeThen.apply(() -> openUrl("https://drive.google.com/file/d/" + d.duplicateOf + "/view"))));
      box.addView(
          menuRow(
              "Trotzdem ablegen (zweite Kopie)",
              true,
              closeThen.apply(
                  () ->
                      changeState(
                          d,
                          x -> {
                            x.allowDuplicate = true;
                            x.duplicateOf = "";
                            x.status = DocRecord.WAITING;
                            x.message = "";
                          },
                          true))));
    }
    // (Erneut) uebertragen: nur vor dem Ablegen (bei abgelegten setzte das frueher den Status zurueck)
    if (!d.isUploaded() && !busy && d.duplicateOf.isEmpty()) {
      box.addView(
          menuRow(
              DocRecord.ERROR.equals(d.status) ? "Erneut versuchen" : "Jetzt übertragen",
              true,
              closeThen.apply(
                  () -> {
                    d.status = DocRecord.WAITING;
                    d.message = "";
                    Store.put(this, d);
                    syncNow();
                  })));
    }
    if (inDrive && local.exists()) {
      box.addView(
          menuRow(
              "In Google Drive öffnen",
              false,
              closeThen.apply(() -> openUrl("https://drive.google.com/file/d/" + d.driveFileId + "/view"))));
    }
    if (!d.isMissingInDrive()) {
      String st = d.stateLabel();
      box.addView(menuRow("Stand & Frist …" + (st.isEmpty() ? "" : "  (" + st + ")"), false, closeThen.apply(() -> stateMenu(d))));
    }
    box.addView(menuRow("Mehr …", false, closeThen.apply(() -> moreMenu(d, local, busy))));

    ScrollView sv = new ScrollView(this);
    sv.addView(box);
    dlg[0] =
        new AlertDialog.Builder(this)
            .setTitle(d.fileName)
            .setView(sv)
            .setNegativeButton("Schließen", null)
            .create();
    dlg[0].show();
  }

  private void addQuick(LinearLayout row, String label, Runnable r) {
    MaterialButton b = Ui.outlineButton(this, label, v -> r.run());
    b.setMinWidth(0);
    b.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
    LinearLayout.LayoutParams lp = Ui.weight(1);
    if (row.getChildCount() > 0) lp.leftMargin = Ui.dp(this, 6);
    row.addView(b, lp);
  }

  /** Eine antippbare Zeile im Dokument-Menue. */
  private View menuRow(String label, boolean important, Runnable r) {
    TextView t = Ui.text(this, label, 16);
    t.setTextColor(important ? Ui.accent(this) : Ui.primaryText(this));
    t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
    t.setBackgroundResource(android.R.drawable.list_selector_background);
    t.setOnClickListener(v -> r.run());
    return t;
  }

  /** Stand (offen/erledigt), Frist und Steuer. */
  private void stateMenu(DocRecord d) {
    List<String> labels = new ArrayList<>();
    List<Runnable> actions = new ArrayList<>();
    if (DocRecord.STATE_OPEN.equals(d.state)) {
      labels.add(d.amount.isEmpty() ? "Als erledigt markieren" : "Als bezahlt markieren");
      actions.add(() -> changeState(d, x -> FristReceiver.markDone(this, x)));
    } else {
      labels.add("Als offen markieren (mit Erinnerung)");
      actions.add(() -> changeState(d, x -> x.state = DocRecord.STATE_OPEN));
    }
    labels.add(d.due.isEmpty() ? "Frist setzen …" : "Frist ändern …");
    actions.add(() -> pickDue(d));
    labels.add(d.tax ? "Nicht mehr steuerrelevant" : "Als steuerrelevant markieren");
    actions.add(() -> changeState(d, x -> x.tax = !x.tax));
    new AlertDialog.Builder(this)
        .setTitle("Stand & Frist")
        .setItems(labels.toArray(new String[0]), (dl, which) -> actions.get(which).run())
        .setNegativeButton("Zurück", (dl, w) -> docMenu(d))
        .show();
  }

  /** Seltenes: zusammenfuegen, trennen, entfernen. */
  private void moreMenu(DocRecord d, File local, boolean busy) {
    List<String> labels = new ArrayList<>();
    List<Runnable> actions = new ArrayList<>();
    // Zusammenfuegen und Trennen nur vor dem Ablegen
    if (!d.isUploaded() && !busy && local.exists()) {
      labels.add("Mit anderem Dokument zusammenfügen …");
      actions.add(() -> chooseMerge(d));
      if (d.pages > 1) {
        labels.add("Dokument trennen …");
        actions.add(() -> chooseSplit(d));
      }
    }
    if (!d.isMissingInDrive()) {
      labels.add(d.isUploaded() ? "Von diesem Handy entfernen" : "Löschen");
      actions.add(() -> confirmDelete(d));
    }
    if (labels.isEmpty()) {
      Ui.toast(this, "Hier gibt es gerade nichts weiter.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Mehr")
        .setItems(labels.toArray(new String[0]), (dl, which) -> actions.get(which).run())
        .setNegativeButton("Zurück", (dl, w) -> docMenu(d))
        .show();
  }

  /** Andere, noch nicht abgelegte Dokumente mit PDF zur Auswahl. */
  private void chooseMerge(DocRecord a) {
    List<DocRecord> others = new ArrayList<>();
    for (DocRecord d : Store.all(this)) {
      if (d.id.equals(a.id) || d.isUploaded() || DocRecord.UPLOADING.equals(d.status)) continue;
      if (new File(d.localPath).exists()) others.add(d);
    }
    if (others.isEmpty()) {
      Ui.toast(this, "Kein anderes Dokument auf dem Handy, das noch nicht abgelegt ist.");
      return;
    }
    String[] names = new String[others.size()];
    for (int i = 0; i < names.length; i++) {
      DocRecord o = others.get(i);
      names[i] = o.fileName + (o.pages > 0 ? " (" + o.pages + " S.)" : "");
    }
    new AlertDialog.Builder(this)
        .setTitle("Anhängen an „" + a.fileName + "“")
        .setItems(
            names,
            (dlg, which) -> {
              DocRecord b = others.get(which);
              new AlertDialog.Builder(this)
                  .setTitle("Zusammenfügen?")
                  .setMessage(
                      "Die Seiten von „" + b.fileName + "“ kommen hinten an „" + a.fileName
                          + "“. Danach gibt es nur noch ein Dokument mit den Angaben von „"
                          + a.fileName + "“.")
                  .setPositiveButton("Zusammenfügen", (d2, w2) -> runMerge(a, b))
                  .setNegativeButton("Abbrechen", null)
                  .show();
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void runMerge(DocRecord a0, DocRecord b0) {
    io.execute(
        () -> {
          DocRecord a = Store.get(this, a0.id);
          DocRecord b = Store.get(this, b0.id);
          if (a == null || b == null || a.isUploaded() || b.isUploaded()
              || DocRecord.UPLOADING.equals(a.status) || DocRecord.UPLOADING.equals(b.status)) {
            runOnUiThread(() -> Ui.toast(this, "Geht gerade nicht (wird übertragen)."));
            return;
          }
          String sa = a.status;
          a.status = DocRecord.HOLD;
          b.status = DocRecord.HOLD;
          Store.put(this, a);
          Store.put(this, b);
          String msg;
          try {
            PdfTools.merge(this, a, b);
            a.status = DocRecord.WAITING;
            a.message = "";
            Store.put(this, a);
            Store.remove(this, b.id);
            AppLog.i(this, "Zusammengefügt: " + b.fileName + " → " + a.fileName);
            msg = "Zusammengefügt: " + a.pages + " Seiten";
          } catch (Exception e) {
            AppLog.e(this, "Zusammenfügen fehlgeschlagen", e);
            a.status = sa;
            b.status = DocRecord.WAITING;
            Store.put(this, a);
            Store.put(this, b);
            msg = "Zusammenfügen fehlgeschlagen: " + e.getMessage();
          }
          final String m = msg;
          runOnUiThread(
              () -> {
                Ui.toast(this, m);
                refresh();
              });
          if (settings.autoUpload()) UploadWorker.enqueue(this);
        });
  }

  private void chooseSplit(DocRecord a) {
    android.widget.NumberPicker np = new android.widget.NumberPicker(this);
    np.setMinValue(1);
    np.setMaxValue(Math.max(1, a.pages - 1));
    np.setValue(1);
    LinearLayout wrap = Ui.column(this, 20);
    TextView t = Ui.text(this, "Trennen nach Seite:", 15);
    wrap.addView(t);
    wrap.addView(np);
    new AlertDialog.Builder(this)
        .setTitle("„" + a.fileName + "“ trennen")
        .setView(wrap)
        .setPositiveButton("Trennen", (d, w) -> runSplit(a, np.getValue()))
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void runSplit(DocRecord a0, int after) {
    io.execute(
        () -> {
          DocRecord a = Store.get(this, a0.id);
          if (a == null || a.isUploaded() || DocRecord.UPLOADING.equals(a.status)) {
            runOnUiThread(() -> Ui.toast(this, "Geht gerade nicht (wird übertragen)."));
            return;
          }
          String sa = a.status;
          a.status = DocRecord.HOLD;
          Store.put(this, a);
          try {
            DocRecord b = PdfTools.split(this, a, after);
            a.status = DocRecord.WAITING;
            a.message = "";
            b.status = DocRecord.WAITING;
            b.message = "";
            Store.put(this, a);
            Store.put(this, b);
            AppLog.i(this, "Getrennt nach Seite " + after + ": " + a.fileName + " + " + b.fileName);
            runOnUiThread(
                () -> {
                  refresh();
                  Ui.toast(this, "Getrennt. Bitte die Angaben des zweiten Teils prüfen.");
                  Intent i = new Intent(this, ReviewActivity.class);
                  i.putExtra(ReviewActivity.EXTRA_EDIT_ID, b.id);
                  startActivity(i);
                });
          } catch (Exception e) {
            AppLog.e(this, "Trennen fehlgeschlagen", e);
            a.status = sa;
            Store.put(this, a);
            runOnUiThread(() -> Ui.toast(this, "Trennen fehlgeschlagen: " + e.getMessage()));
          }
        });
  }

  /** Stand/Frist/Steuer aendern; bei abgelegten Dokumenten die Metadaten im Archiv nachziehen. */
  private void changeState(DocRecord d, java.util.function.Consumer<DocRecord> change) {
    changeState(d, change, false);
  }

  /** Wie oben; mit upload=true wird danach die Uebertragung angestossen. */
  private void changeState(DocRecord d, java.util.function.Consumer<DocRecord> change, boolean upload) {
    io.execute(
        () -> {
          DocRecord fresh = Store.get(this, d.id);
          if (fresh == null) return;
          change.accept(fresh);
          if (fresh.isUploaded()) fresh.metaDirty = true;
          Store.put(this, fresh);
          if (upload) UploadWorker.startNow(this);
          else if (fresh.metaDirty) UploadWorker.enqueue(this);
          runOnUiThread(this::refresh);
        });
  }

  // ------------------------------------------------------------------ Datei in Drive verschwunden

  /** Datei aus dem Papierkorb von Drive zurueckholen. */
  private void restoreFromTrash(DocRecord d) {
    io.execute(
        () -> {
          String msg;
          try {
            DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
            api.untrash(d.driveFileId);
            DocRecord fresh = Store.get(this, d.id);
            if (fresh != null) {
              fresh.driveMissing = "";
              Store.put(this, fresh);
            }
            AppLog.i(this, "Aus dem Drive-Papierkorb zurückgeholt: " + d.fileName);
            msg = "Wieder in Google Drive";
          } catch (DriveApi.HttpException e) {
            AppLog.e(this, "Zurückholen fehlgeschlagen", e);
            if (e.code == 404) {
              DocRecord fresh = Store.get(this, d.id);
              if (fresh != null) {
                fresh.driveMissing = DriveApi.STATE_GONE;
                Store.put(this, fresh);
              }
              msg = "Die Datei ist nicht mehr im Papierkorb (endgültig gelöscht).";
            } else {
              msg = "Zurückholen fehlgeschlagen: " + e.getMessage();
            }
          } catch (Exception e) {
            AppLog.e(this, "Zurückholen fehlgeschlagen", e);
            msg = "Zurückholen fehlgeschlagen: " + e.getMessage();
          }
          final String m = msg;
          runOnUiThread(
              () -> {
                Ui.toast(this, m);
                refresh();
              });
        });
  }

  /** Geloeschte Datei aus der Kopie auf dem Handy neu ablegen (gleicher Ordner, gleiche Angaben). */
  private void uploadAgain(DocRecord d) {
    changeState(
        d,
        x -> {
          x.driveFileId = "";
          x.driveMissing = "";
          x.duplicateOf = "";
          x.status = DocRecord.WAITING;
          x.message = "";
          x.metaDirty = false;
          x.relocate = false;
        },
        true);
    Ui.toast(this, "Wird neu abgelegt");
  }

  /** Eintrag eines verschwundenen Dokuments entfernen, samt Metadaten (Archiv-Eintrag) in Drive. */
  private void confirmRemoveMissing(DocRecord d) {
    boolean trashed = DriveApi.STATE_TRASHED.equals(d.driveMissing);
    new AlertDialog.Builder(this)
        .setTitle("Eintrag entfernen?")
        .setMessage(
            "„" + d.fileName + "“ verschwindet aus PaperOtter und aus dem Archiv."
                + (trashed
                    ? " Die PDF bleibt im Drive-Papierkorb, bis Google sie nach 30 Tagen löscht."
                    : "")
                + (new File(d.localPath).exists() ? " Die Kopie auf dem Handy wird gelöscht." : ""))
        .setPositiveButton(
            "Entfernen",
            (dlg, w) ->
                io.execute(
                    () -> {
                      String msg = "Eintrag entfernt";
                      try {
                        DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
                        new DriveArchive(this, settings, api).trashMetadata(d.id);
                      } catch (Exception e) {
                        AppLog.e(this, "Archiv-Eintrag nicht entfernt", e);
                        msg = "Eintrag entfernt. Im Archiv steht er noch (Drive nicht erreichbar).";
                      }
                      Store.remove(this, d.id);
                      AppLog.i(this, "Verschwundenes Dokument entfernt: " + d.fileName);
                      final String m = msg;
                      runOnUiThread(
                          () -> {
                            Ui.toast(this, m);
                            lastSignature = null;
                            refresh();
                          });
                    }))
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void pickDue(DocRecord d) {
    java.time.LocalDate start;
    try {
      start = java.time.LocalDate.parse(d.due);
    } catch (Exception e) {
      start = java.time.LocalDate.now().plusDays(14);
    }
    android.app.DatePickerDialog dlg =
        new android.app.DatePickerDialog(
            this,
            (view, y, m, day) ->
                changeState(
                    d,
                    x -> {
                      x.due = java.time.LocalDate.of(y, m + 1, day).toString();
                      x.reminded = 0;
                      if (x.state.isEmpty()) x.state = DocRecord.STATE_OPEN;
                    }),
            start.getYear(),
            start.getMonthValue() - 1,
            start.getDayOfMonth());
    if (!d.due.isEmpty()) {
      dlg.setButton(
          android.app.DatePickerDialog.BUTTON_NEUTRAL,
          "Frist entfernen",
          (di, w) ->
              changeState(
                  d,
                  x -> {
                    x.due = "";
                    x.reminded = 0;
                  }));
    }
    dlg.show();
  }

  private void confirmDelete(DocRecord d) {
    String msg =
        d.isUploaded()
            ? "Die PDF bleibt " + (d.nasPath.isEmpty() ? "in Google Drive" : d.driveFileId.isEmpty() ? "auf dem NAS" : "in Google Drive und auf dem NAS") + ". Nur der Eintrag auf diesem Handy wird entfernt."
            : "Das Dokument wurde noch nicht übertragen und geht verloren.";
    new AlertDialog.Builder(this)
        .setTitle(d.isUploaded() ? "Vom Handy entfernen?" : "Dokument löschen?")
        .setMessage(msg)
        .setPositiveButton(
            "Löschen",
            (dlg, w) -> {
              Store.remove(this, d.id);
              refresh();
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private Uri fileUri(File f) {
    return FileProvider.getUriForFile(this, getPackageName() + ".files", f);
  }

  private void sharePdf(File f, String name) {
    Intent i = new Intent(Intent.ACTION_SEND);
    i.setType("application/pdf");
    i.putExtra(Intent.EXTRA_STREAM, fileUri(f));
    i.putExtra(Intent.EXTRA_SUBJECT, name);
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    startActivity(Intent.createChooser(i, "PDF teilen"));
  }

  private void openUrl(String url) {
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    } catch (ActivityNotFoundException e) {
      Ui.toast(this, "Kein Browser gefunden.");
    }
  }

  // ------------------------------------------------------------------ Import und Teilen

  private void handleShareIntent(Intent intent) {
    if (intent == null) return;
    String action = intent.getAction();
    if (ACTION_SCAN.equals(action)) {
      // Verknuepfung "Scannen" oder Schnellzugriff-Kachel
      intent.setAction(Intent.ACTION_MAIN);
      startActivity(new Intent(this, ScanActivity.class));
      return;
    }
    List<Uri> uris = new ArrayList<>();
    if (Intent.ACTION_SEND.equals(action)) {
      Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM);
      if (u != null) uris.add(u);
    } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
      ArrayList<Parcelable> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
      if (list != null) for (Parcelable p : list) if (p instanceof Uri) uris.add((Uri) p);
    } else {
      return;
    }
    // Intent nicht erneut auswerten (z. B. nach Drehen des Bildschirms)
    intent.setAction(Intent.ACTION_MAIN);
    handleImport(uris);
  }

  private String displayName(Uri uri) {
    try (android.database.Cursor c =
        getContentResolver()
            .query(uri, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) return c.getString(0);
    } catch (Exception ignored) {
      // dann ohne Namen
    }
    return "import";
  }

  /** Bilder gehen in den Zuschnitt, ein PDF direkt in die Pruefung. */
  private void handleImport(List<Uri> uris) {
    if (uris == null || uris.isEmpty()) return;
    Ui.toast(this, "Import läuft…");
    io.execute(
        () -> {
          ArrayList<String> images = new ArrayList<>();
          ArrayList<String> pdfs = new ArrayList<>();
          File dir = new File(getCacheDir(), "import_" + System.currentTimeMillis());
          dir.mkdirs();
          int n = 0;
          for (Uri u : uris) {
            try {
              String type = getContentResolver().getType(u);
              boolean isPdf =
                  "application/pdf".equals(type)
                      || (type == null && u.toString().toLowerCase(Locale.ROOT).endsWith(".pdf"));
              if (isPdf) {
                // Name der Datei behalten: daraus wird der Betreff, wenn im Text keiner steht
                File sub = new File(dir, String.valueOf(n++));
                sub.mkdirs();
                File pdf = new File(sub, PdfViewerActivity.safePdfName(displayName(u)));
                copy(u, pdf);
                pdfs.add(pdf.getAbsolutePath());
              } else {
                File img = new File(dir, "img_" + (n++));
                copy(u, img);
                images.add(Uri.fromFile(img).toString());
              }
            } catch (Exception e) {
              AppLog.e(this, "Import fehlgeschlagen", e);
            }
          }
          runOnUiThread(
              () -> {
                if (!pdfs.isEmpty()) {
                  // Jedes PDF wird ein eigenes Dokument und nacheinander geprueft
                  ArrayList<String> queue = new ArrayList<>();
                  for (String p : pdfs) queue.add(ReviewActivity.QUEUE_PDF + p);
                  ReviewActivity.startQueue(this, queue);
                  if (pdfs.size() > 1) Ui.toast(this, pdfs.size() + " PDFs werden nacheinander geprüft");
                  if (!images.isEmpty()) {
                    Ui.toast(this, "Bilder bitte getrennt von PDFs importieren.");
                  }
                } else if (!images.isEmpty()) {
                  Intent i = new Intent(this, ScanActivity.class);
                  i.putStringArrayListExtra(ScanActivity.EXTRA_IMPORT, images);
                  startActivity(i);
                } else {
                  Ui.toast(this, "Import fehlgeschlagen.");
                }
              });
        });
  }

  private void copy(Uri from, File to) throws Exception {
    try (InputStream in = getContentResolver().openInputStream(from);
        OutputStream out = new FileOutputStream(to)) {
      if (in == null) throw new IllegalStateException("Datei nicht lesbar");
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
  }

  // ------------------------------------------------------------------ Menue

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.shutdown();
  }
}
