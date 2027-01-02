package de.papernest.drive;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.material.button.MaterialButton;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Einstellungen: Google Drive, Profile, Scan, Uebertragung, Protokoll. */
public class SettingsActivity extends AppCompatActivity {

  /** Unterseite; ohne = Uebersicht. */
  public static final String EXTRA_SECTION = "section";

  public static final String SECTION_ACCOUNTS = "konten";
  public static final String SECTION_FILING = "ablage";
  public static final String SECTION_SCAN = "scan";
  public static final String SECTION_TRANSFER = "uebertragung";
  public static final String SECTION_DUE = "fristen";
  public static final String SECTION_LEARNED = "gelernt";
  public static final String SECTION_SECURITY = "sicherheit";
  public static final String SECTION_HELP = "hilfe";

  /** Bereiche der Uebersicht: Schluessel, Titel, Beschreibung. */
  private static final String[][] SECTIONS = {
    {SECTION_ACCOUNTS, "Speicherort & Konten", "Google Drive, NAS, Zielordner"},
    {SECTION_FILING, "Ablage & Ordner", "Ablage-Profil, Regeln, Profile, Archiv-Datei"},
    {SECTION_SCAN, "Scan & Texterkennung", "Qualität, Farbe, automatisch auslösen, Texterkennung"},
    {SECTION_TRANSFER, "Übertragung", "Automatisch, nur WLAN, lokale Kopien"},
    {SECTION_DUE, "Fristen & Erinnerungen", "Wann PaperOtter an offene Fristen erinnert"},
    {SECTION_LEARNED, "Gelerntes", "Zuordnungen, gemerkte Betreffs, falsche Daten"},
    {SECTION_SECURITY, "Sicherheit", "App-Sperre"},
    {SECTION_HELP, "Hilfe & Diagnose", "Protokoll, Version, Lizenzen"},
  };

  /** Eine Unterseite der Einstellungen oeffnen. */
  public static void open(android.content.Context ctx, String section) {
    Intent i = new Intent(ctx, SettingsActivity.class);
    i.putExtra(EXTRA_SECTION, section);
    ctx.startActivity(i);
  }

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private Settings settings;
  /** null = Uebersicht */
  private String section;
  private TextView accountsSummary;

  private TextView driveStatus;
  private TextView folderText;
  private MaterialButton connectButton;
  private MaterialButton folderButton;
  private TextView archiveInfo;
  private LinearLayout driveBox;
  private LinearLayout nasBox;
  private TextView nasStatus;
  private EditText nasHost;
  private EditText nasShare;
  private EditText nasUser;
  private EditText nasPassword;
  private LinearLayout profileBox;
  private final java.util.List<EditText> profileFields = new java.util.ArrayList<>();

  private final ActivityResultLauncher<IntentSenderRequest> authLauncher =
      registerForActivityResult(
          new ActivityResultContracts.StartIntentSenderForResult(),
          res -> {
            AppLog.i(
                this,
                "Google-Anmeldung zurück: resultCode="
                    + res.getResultCode()
                    + (res.getData() == null ? ", keine Daten" : ""));
            // Auch bei "abgebrochen" liefert Google oft den eigentlichen Fehler im Intent mit
            if (res.getData() != null) {
              try {
                AuthorizationResult r =
                    Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(res.getData());
                if (res.getResultCode() == Activity.RESULT_OK || r.getAccessToken() != null) {
                  onAuthorized(r.getAccessToken());
                  return;
                }
              } catch (ApiException e) {
                showAuthError(e);
                return;
              } catch (Exception e) {
                AppLog.e(this, "Antwort der Google-Anmeldung nicht lesbar", e);
              }
            }
            setAuthError(
                "Anmeldung ohne Ergebnis beendet (Code "
                    + res.getResultCode()
                    + "). Häufigste Ursache: In der Google Cloud Console fehlt der Android-Client"
                    + " mit Paketname de.papernest.drive und dem SHA-1 aus den Release-Notizen, oder"
                    + " dein Konto ist nicht als Testnutzer eingetragen.");
          });

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    settings = new Settings(this);
    section = getIntent().getStringExtra(EXTRA_SECTION);
    String title = "Einstellungen";
    for (String[] sct : SECTIONS) if (sct[0].equals(section)) title = sct[1];
    setTitle(title);
    if (section != null && getSupportActionBar() != null) {
      getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }
    buildUi();
  }

  @Override
  public boolean onSupportNavigateUp() {
    finish();
    return true;
  }

  /** Uebersicht: eine Zeile je Bereich, unten die Leiste. */
  private void buildOverview() {
    ScrollView scroll = new ScrollView(this);
    LinearLayout col = Ui.column(this, 8);
    scroll.addView(col);
    for (String[] sct : SECTIONS) {
      LinearLayout row = Ui.column(this, 0);
      row.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14));
      row.setBackgroundResource(android.R.drawable.list_selector_background);
      LinearLayout line = Ui.row(this);
      TextView t = Ui.text(this, sct[1], 17);
      t.setTextColor(Ui.primaryText(this));
      line.addView(t, Ui.weight(1));
      TextView arrow = Ui.text(this, "›", 22);
      arrow.setTextColor(Ui.secondaryText(this));
      line.addView(arrow);
      row.addView(line);
      TextView sub = Ui.text(this, sct[2], 13);
      sub.setTextColor(Ui.secondaryText(this));
      row.addView(sub);
      if (SECTION_ACCOUNTS.equals(sct[0])) accountsSummary = sub;
      row.setOnClickListener(v -> open(this, sct[0]));
      col.addView(row);
    }
    TextView ver = Ui.text(this, "PaperOtter " + App.BuildConfigHelper.version(getApplication()), 13);
    ver.setTextColor(Ui.secondaryText(this));
    ver.setPadding(Ui.dp(this, 12), Ui.dp(this, 16), 0, Ui.dp(this, 16));
    col.addView(ver);
    setContentView(NavBar.wrap(this, scroll, NavBar.SETTINGS));
  }

  /** Kurzer Stand von Drive/NAS in der Uebersicht (rot, wenn etwas fehlt). */
  private void refreshOverview() {
    if (accountsSummary == null) return;
    List<String> parts = new java.util.ArrayList<>();
    boolean problem = false;
    if (settings.useDrive()) {
      if (settings.driveConnected()) {
        String email = settings.driveEmail();
        parts.add("Google Drive" + (email.isEmpty() ? "" : " · " + email));
      } else {
        parts.add("Google Drive nicht verbunden");
        problem = true;
      }
    }
    if (settings.useNas()) {
      if (!settings.nasConfigured()) {
        parts.add("NAS nicht eingerichtet");
        problem = true;
      } else {
        parts.add("NAS" + (settings.lastNasError().isEmpty() ? "" : " (Problem)"));
      }
    }
    accountsSummary.setText(String.join("\n", parts));
    accountsSummary.setTextColor(problem ? Ui.error(this) : Ui.secondaryText(this));
  }

  @Override
  protected void onResume() {
    super.onResume();
    refreshOverview();
    refreshDrive();
    refreshArchive();
    refreshSections();
    refreshNas();
    // Neuer Zielordner gewaehlt: dort vorhandenes Archiv uebernehmen bzw. anlegen
    if (settings.useDrive() && settings.driveConnected() && settings.pairedArchiveId().isEmpty()) {
      reloadArchive(true);
    }
  }

  // ---------------------------------------------------------------- Aufbau

  /** Uebersicht (ohne Bereich) oder eine Unterseite. */
  private void buildUi() {
    if (section == null) {
      buildOverview();
      return;
    }
    ScrollView scroll = new ScrollView(this);
    LinearLayout col = Ui.column(this, 16);
    scroll.addView(col);
    switch (section) {
      case SECTION_ACCOUNTS:
        buildAccounts(col);
        break;
      case SECTION_FILING:
        buildFiling(col);
        break;
      case SECTION_SCAN:
        buildScan(col);
        break;
      case SECTION_TRANSFER:
        buildTransfer(col);
        break;
      case SECTION_DUE:
        buildDue(col);
        break;
      case SECTION_LEARNED:
        buildLearned(col);
        break;
      case SECTION_SECURITY:
        buildSecurity(col);
        break;
      case SECTION_HELP:
        buildHelp(col);
        break;
      default:
        break;
    }
    setContentView(scroll);
  }

  private void buildAccounts(LinearLayout col) {
    // ---------- Speicherort ----------
    col.addView(Ui.title(this, "Speicherort"));
    Spinner mode = Ui.spinner(this, Settings.STORE_LABELS, settings.storageMode());
    mode.setOnItemSelectedListener(
        onSelect(
            pos -> {
              if (pos == settings.storageMode()) return;
              settings.setStorageMode(pos);
              refreshSections();
              refreshArchive();
              io.execute(() -> UploadWorker.startNow(this));
            }));
    col.addView(mode);
    TextView modeTip =
        Ui.text(
            this,
            "Bei „Google Drive und NAS“ landet jedes Dokument an beiden Orten. Ist das NAS"
                + " unterwegs nicht erreichbar, wartet die NAS-Kopie, bis du wieder im Heimnetz bist.",
            13);
    modeTip.setTextColor(Ui.secondaryText(this));
    col.addView(modeTip);

    // ---------- Google Drive ----------
    driveBox = Ui.column(this, 0);
    col.addView(driveBox);
    driveBox.addView(Ui.title(this, "Google Drive"));
    driveStatus = Ui.text(this, "", 15);
    driveBox.addView(driveStatus);
    connectButton = Ui.button(this, "Verbinden", v -> toggleConnection());
    driveBox.addView(connectButton, Ui.margins(this, 8, 0));
    driveBox.addView(Ui.label(this, "Zielordner in Drive"));
    folderText = Ui.text(this, "", 15);
    driveBox.addView(folderText);
    LinearLayout folderRow = Ui.row(this);
    folderButton =
        Ui.outlineButton(this, "Ordner wählen", v -> startActivity(new Intent(this, FolderPickerActivity.class)));
    MaterialButton resetFolder =
        Ui.outlineButton(
            this,
            "Standard",
            v -> {
              settings.setRootFolder("", "Meine Ablage / PaperOtter");
              settings.setPairedArchiveId("");
              refreshDrive();
              reloadArchive(true);
            });
    folderRow.addView(folderButton, Ui.weight(1.4f));
    LinearLayout.LayoutParams lp = Ui.weight(1);
    lp.leftMargin = Ui.dp(this, 8);
    folderRow.addView(resetFolder, lp);
    driveBox.addView(folderRow);
    TextView structure =
        Ui.text(
            this,
            "Ablage: Zielordner / [Profil /] Kategorie [/ Kurs] [/ Jahr] / Datei. Vorhandene"
                + " Ordner mit gleichem Namen werden übernommen, nicht doppelt angelegt. Liegt im"
                + " Zielordner schon ein PaperOtter-Archiv (z. B. vom NAS kopiert), wird es übernommen.",
            13);
    structure.setTextColor(Ui.secondaryText(this));
    driveBox.addView(structure);

    // ---------- NAS ----------
    nasBox = Ui.column(this, 0);
    col.addView(nasBox);
    nasBox.addView(Ui.title(this, "NAS (SMB)"));
    nasStatus = Ui.text(this, "", 15);
    nasBox.addView(nasStatus);
    nasBox.addView(Ui.label(this, "Adresse (IP oder Name)"));
    nasHost = Ui.edit(this, settings.nasHost(), "z. B. 192.168.0.10");
    nasHost.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
    nasBox.addView(nasHost);
    nasBox.addView(Ui.label(this, "Freigabe und Ordner"));
    nasShare = Ui.edit(this, settings.nasShare(), "z. B. Dokumente oder home/Scans");
    nasShare.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
    nasBox.addView(nasShare);
    nasBox.addView(Ui.label(this, "Benutzer (leer = Gast)"));
    nasUser = Ui.edit(this, settings.nasUser(), "z. B. alex");
    nasUser.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    nasBox.addView(nasUser);
    nasBox.addView(Ui.label(this, "Passwort"));
    nasPassword = Ui.edit(this, "", settings.nasPassword().isEmpty() ? "" : "gespeichert – leer lassen = unverändert");
    nasPassword.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    nasBox.addView(nasPassword);
    nasBox.addView(Ui.button(this, "Speichern und Verbindung testen", v -> saveAndTestNas()), Ui.margins(this, 8, 0));
    TextView nasTip =
        Ui.text(
            this,
            "Ablage wie bei PaperNest 0.2.1: Freigabe / [Profil /] Kategorie [/ Kurs] [/ Jahr] / Datei,"
                + " Einstellungen in .papernest. Liegt dort schon ein Archiv vom NAS, wird es"
                + " übernommen. Das Passwort wird verschlüsselt auf dem Handy gespeichert.",
            13);
    nasTip.setTextColor(Ui.secondaryText(this));
    nasBox.addView(nasTip);
  }

  private void buildFiling(LinearLayout col) {
    col.addView(Ui.title(this, "Ablage-Profil"));
    col.addView(hint("Ordnerbaum, Regeln für das automatische Einsortieren, Absender-Kurznamen und Dateinamen."));
    col.addView(
        Ui.button(
            this,
            "Ablage-Profil: Ordner, Regeln, Absender …",
            v -> startActivity(new Intent(this, ArchiveEditorActivity.class))),
        Ui.margins(this, 4, 0));
    col.addView(rulebookButton(), Ui.margins(this, 0, 0));
    col.addView(
        switchRow(
            "Nach dem Speichern „Immer so ablegen?“ fragen",
            settings.askRules(),
            b -> {
              settings.setAskRules(b);
              if (b) settings.clearDeclinedRules();
            }));
    col.addView(
        switchRow(
            "Ordner je Profil (aus: Kategorien direkt im Zielordner)",
            settings.profileFolders(),
            b -> {
              settings.setProfileFolders(b);
              settings.clearFolderCache();
            }));
    col.addView(
        switchRow(
            "Unterordner nach Jahr (alle Kategorien)",
            settings.yearFolders(),
            b -> {
              settings.setYearFolders(b);
              settings.clearFolderCache();
            }));
    col.addView(Ui.title(this, "Profile"));
    profileBox = Ui.column(this, 0);
    col.addView(profileBox);
    col.addView(
        Ui.outlineButton(this, "Profile speichern", v -> saveProfiles()), Ui.margins(this, 4, 0));
    col.addView(Ui.title(this, "Archiv-Datei (für Fortgeschrittene)"));
    archiveInfo = Ui.text(this, "", 14);
    col.addView(archiveInfo);
    LinearLayout archRow = Ui.row(this);
    archRow.addView(
        Ui.outlineButton(this, "Archiv neu laden", v -> reloadArchive(false)), Ui.weight(1));
    LinearLayout.LayoutParams lpA = Ui.weight(1);
    lpA.leftMargin = Ui.dp(this, 8);
    archRow.addView(Ui.outlineButton(this, "Einträge ansehen", v -> showArchiveItems()), lpA);
    col.addView(archRow);
    col.addView(
        Ui.outlineButton(this, "Archiv neu koppeln", v -> confirmRepair()), Ui.margins(this, 0, 0));
    col.addView(
        Ui.outlineButton(this, "Archiv im Speicherort ersetzen …", v -> confirmReplace()),
        Ui.margins(this, 0, 0));
    TextView archTip =
        Ui.text(
            this,
            "Profile, Kategorien und Dokumenttypen stehen wie bei PaperOtter auf dem NAS in"
                + " .papernest/Konfiguration/Archiv.json im Zielordner. Jeder Eintrag hat eine feste"
                + " UUID, die Ordner in Drive sind damit markiert. Umbenennen in der Archiv.json"
                + " benennt den Ordner beim nächsten Upload mit um. Ordner dürfen in Drive auch"
                + " verschoben werden, die App findet sie über die UUID.",
            13);
    archTip.setTextColor(Ui.secondaryText(this));
    col.addView(archTip);
    refreshArchive();
  }

  private void buildScan(LinearLayout col) {
    // ---------- Scan ----------
    col.addView(Ui.title(this, "Scan"));
    col.addView(Ui.label(this, "Scanqualität"));
    Spinner quality = Ui.spinner(this, Settings.QUALITY_LABELS, settings.quality());
    quality.setOnItemSelectedListener(onSelect(settings::setQuality));
    col.addView(quality);
    col.addView(Ui.label(this, "Farbmodus"));
    Spinner color = Ui.spinner(this, Settings.COLOR_LABELS, settings.colorMode());
    color.setOnItemSelectedListener(onSelect(settings::setColorMode));
    col.addView(color);
    col.addView(Ui.label(this, "Automatisch auslösen"));
    Spinner auto = Ui.spinner(this, Settings.AUTO_LABELS, settings.autoCapture());
    auto.setOnItemSelectedListener(onSelect(settings::setAutoCapture));
    col.addView(auto);
    TextView autoTip =
        Ui.text(
            this,
            "Für den Ständer: Liegt das Blatt etwa eine Sekunde ruhig, nimmt die App es selbst auf."
                + " Umschalten geht auch direkt in der Kamera.",
            13);
    autoTip.setTextColor(Ui.secondaryText(this));
    col.addView(autoTip);
    col.addView(switchRow("Lokale Texterkennung", settings.ocrEnabled(), settings::setOcrEnabled));
    col.addView(Ui.label(this, "Texterkennung"));
    Spinner ocrMode = Ui.spinner(this, Settings.OCR_LABELS, settings.ocrAccurate() ? 1 : 0);
    ocrMode.setOnItemSelectedListener(
        onSelect(
            pos -> {
              settings.setOcrAccurate(pos == 1);
              io.execute(() -> Ocr.releaseUnused(this));
            }));
    col.addView(ocrMode);
    TextView ocrTip =
        Ui.text(
            this,
            Ocr.bestAvailable(this)
                ? "„Genau“ erkennt schlechte Scans, kleine Schrift und Umlaute meist besser und"
                    + " findet Absender, Datum und Betrag zuverlässiger, braucht aber etwa doppelt"
                    + " so lange pro Seite. Die automatische Drehung nutzt immer die schnelle Stufe."
                : "Die genauen Sprachdaten fehlen in diesem Bau – es wird „Schnell“ verwendet.",
            13);
    ocrTip.setTextColor(Ui.secondaryText(this));
    col.addView(ocrTip);
  }

  private void buildTransfer(LinearLayout col) {
    // ---------- Uebertragung ----------
    col.addView(Ui.title(this, "Übertragung"));
    col.addView(switchRow("Automatisch übertragen", settings.autoUpload(), settings::setAutoUpload));
    col.addView(
        switchRow(
            "Nur über WLAN übertragen",
            settings.wifiOnly(),
            b -> {
              settings.setWifiOnly(b);
              io.execute(() -> UploadWorker.startNow(this));
            }));
    col.addView(switchRow("Neue lokale PDFs nach Upload behalten", settings.keepLocal(), settings::setKeepLocal));
    col.addView(Ui.label(this, "Lokale Kopien automatisch löschen (wenn sicher in Drive)"));
    String[] cleanupLabels = {"Nie", "Nach 7 Tagen", "Nach 30 Tagen", "Nach 90 Tagen"};
    int[] cleanupDays = {0, 7, 30, 90};
    int cleanupSel = 0;
    for (int i = 0; i < cleanupDays.length; i++) if (cleanupDays[i] == settings.cleanupDays()) cleanupSel = i;
    Spinner cleanup = Ui.spinner(this, cleanupLabels, cleanupSel);
    cleanup.setOnItemSelectedListener(
        onSelect(
            pos -> {
              settings.setCleanupDays(cleanupDays[pos]);
              io.execute(() -> Cleanup.run(this));
            }));
    col.addView(cleanup);
    col.addView(
        Ui.outlineButton(
            this,
            "Übertragungen abbrechen",
            v -> {
              UploadWorker.cancel(this);
              Ui.toast(this, "Übertragungen abgebrochen. Sie starten beim nächsten Speichern neu.");
            }),
        Ui.margins(this, 8, 0));
  }

  private void buildDue(LinearLayout col) {
    // ---------- Fristen ----------
    col.addView(Ui.title(this, "Fristen"));
    col.addView(Ui.label(this, "Erinnerung an offene Fristen"));
    int remSel = 1;
    for (int i = 0; i < Settings.REMINDER_DAYS.length; i++) {
      if (Settings.REMINDER_DAYS[i] == settings.reminderDays()) remSel = i;
    }
    Spinner reminder = Ui.spinner(this, Settings.REMINDER_LABELS, remSel);
    reminder.setOnItemSelectedListener(onSelect(pos -> settings.setReminderDays(Settings.REMINDER_DAYS[pos])));
    col.addView(reminder);
    TextView remTip =
        Ui.text(
            this,
            "Zusätzlich am Tag der Frist. Erinnert wird an Dokumente mit Stand „Offen“ und Frist;"
                + " in der Benachrichtigung kannst du sie gleich als erledigt markieren.",
            13);
    remTip.setTextColor(Ui.secondaryText(this));
    col.addView(remTip);
  }

  private void buildLearned(LinearLayout col) {
    col.addView(Ui.title(this, "Standardregelwerk"));
    col.addView(
        hint(
            "Welche Dokumentarten PaperOtter kennt und in welchen Ordner sie kommen."
                + " Hier kannst du alles anpassen."));
    col.addView(rulebookButton(), Ui.margins(this, 4, 0));
    col.addView(Ui.title(this, "Gelernte Zuordnungen"));
    col.addView(hint("Was PaperOtter beim Ablegen gelernt hat (Absender → Ordner)."));
    col.addView(
        Ui.outlineButton(this, "Gelernte Zuordnungen ansehen", v -> showRules()), Ui.margins(this, 4, 0));
    col.addView(Ui.title(this, "Gemerkte Betreffs"));
    col.addView(
        Ui.outlineButton(
            this,
            "Liste leeren",
            v -> {
              settings.clearSubjects();
              Ui.toast(this, "Gemerkte Betreffs gelöscht");
            }));

    col.addView(Ui.title(this, "Gelernte Daten"));
    TextView datesInfo =
        Ui.text(
            this,
            "Ersetzt du beim Prüfen ein erkanntes Datum durch ein über ein Jahr späteres (z. B. weil"
                + " dein Geburtsdatum erkannt wurde), nimmt PaperOtter dieses Datum künftig nicht mehr"
                + " als Dokumentdatum. Gelernt: "
                + settings.ignoredDates().size(),
            13);
    datesInfo.setTextColor(Ui.secondaryText(this));
    col.addView(datesInfo);
    col.addView(
        Ui.outlineButton(
            this,
            "Gelernte Daten vergessen",
            v -> {
              settings.clearIgnoredDates();
              Ui.toast(this, "Gelernte Daten gelöscht");
            }));
  }

  private void buildSecurity(LinearLayout col) {
    col.addView(Ui.title(this, "Sicherheit"));
    col.addView(
        switchRow(
            "App-Sperre (Fingerabdruck oder PIN)",
            settings.appLock(),
            on -> {
              if (on && !AppLock.available(this)) {
                Ui.toast(this, "Richte zuerst eine Displaysperre oder einen Fingerabdruck im Handy ein.");
                settings.setAppLock(false);
                recreate();
                return;
              }
              settings.setAppLock(on);
              AppLock.markUnlocked();
              Ui.toast(
                  this,
                  on
                      ? "App-Sperre an. Beim nächsten Öffnen fragt PaperOtter nach dem Entsperren."
                      : "App-Sperre aus");
            }));
  }

  private void buildHelp(LinearLayout col) {
    col.addView(Ui.title(this, "Diagnose"));
    LinearLayout logRow = Ui.row(this);
    logRow.addView(Ui.outlineButton(this, "Geräteprotokoll", v -> showText("Geräteprotokoll", AppLog.read(this))), Ui.weight(1));
    LinearLayout.LayoutParams lp2 = Ui.weight(1);
    lp2.leftMargin = Ui.dp(this, 8);
    logRow.addView(
        Ui.outlineButton(
            this,
            "Protokoll leeren",
            v -> {
              AppLog.clear(this);
              Ui.toast(this, "Protokoll geleert");
            }),
        lp2);
    col.addView(logRow);
    col.addView(Ui.outlineButton(this, "Protokoll teilen (z. B. per Mail)", v -> shareLog()));

    col.addView(Ui.title(this, "Info"));
    col.addView(Ui.text(this, "PaperOtter " + App.BuildConfigHelper.version(getApplication()), 14));
    col.addView(
        Ui.outlineButton(this, "Open-Source-Lizenzen", v -> showText("Lizenzen", licenses())),
        Ui.margins(this, 4, 24));
  }

  /** Kurzer grauer Hinweistext. */
  private TextView hint(String text) {
    TextView t = Ui.text(this, text, 13);
    t.setTextColor(Ui.secondaryText(this));
    return t;
  }

  private LinearLayout switchRow(String label, boolean value, Consumer<Boolean> onChange) {
    LinearLayout r = Ui.row(this);
    r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
    TextView t = Ui.text(this, label, 15);
    r.addView(t, Ui.weight(1));
    SwitchCompat sw = new SwitchCompat(this);
    sw.setChecked(value);
    sw.setOnCheckedChangeListener((b, checked) -> onChange.accept(checked));
    r.addView(sw);
    return r;
  }

  private static AdapterView.OnItemSelectedListener onSelect(Consumer<Integer> c) {
    return new AdapterView.OnItemSelectedListener() {
      @Override
      public void onItemSelected(AdapterView<?> parent, android.view.View view, int pos, long id) {
        c.accept(pos);
      }

      @Override
      public void onNothingSelected(AdapterView<?> parent) {}
    };
  }

  // ---------------------------------------------------------------- Google Drive

  private void refreshDrive() {
    if (driveStatus == null) return; // andere Unterseite
    if (settings.driveConnected()) {
      String email = settings.driveEmail();
      driveStatus.setText("Verbunden" + (email.isEmpty() ? "" : " als " + email));
      connectButton.setText("Trennen");
    } else {
      String err = settings.lastAuthError();
      driveStatus.setText(
          err.isEmpty()
              ? "Nicht verbunden. Melde dich mit deinem Google-Konto an."
              : "Nicht verbunden.\nLetzter Versuch: " + err);
      connectButton.setText("Mit Google Drive verbinden");
    }
    folderText.setText(settings.rootFolderName());
    Ui.enable(folderButton, settings.driveConnected());
  }

  private void toggleConnection() {
    if (settings.driveConnected()) {
      new AlertDialog.Builder(this)
          .setTitle("Google Drive trennen?")
          .setMessage("Bereits hochgeladene Dateien bleiben in Drive. Neue Scans warten auf dem Handy.")
          .setPositiveButton(
              "Trennen",
              (d, w) -> {
                UploadWorker.cancel(this);
                io.execute(
                    () -> {
                      DriveAuth.revoke(this);
                      settings.setDriveAccount(false, "");
                      runOnUiThread(this::refreshDrive);
                    });
              })
          .setNegativeButton("Abbrechen", null)
          .show();
    } else {
      connect();
    }
  }

  private void connect() {
    driveStatus.setText("Anmeldung läuft…");
    DriveAuth.authorize(this)
        .addOnSuccessListener(
            r -> {
              if (r.hasResolution() && r.getPendingIntent() != null) {
                authLauncher.launch(
                    new IntentSenderRequest.Builder(r.getPendingIntent().getIntentSender()).build());
              } else {
                onAuthorized(r.getAccessToken());
              }
            })
        .addOnFailureListener(this::showAuthError);
  }

  private void onAuthorized(String token) {
    if (token == null) {
      setAuthError("Kein Zugriff erhalten. Bitte erneut versuchen.");
      return;
    }
    driveStatus.setText("Verbindung wird geprüft…");
    io.execute(
        () -> {
          try {
            String email = new DriveApi(token).accountEmail();
            settings.setDriveAccount(true, email);
            settings.setLastAuthError("");
            AppLog.i(this, "Google Drive verbunden: " + email);
            String archiveMsg = "";
            try {
              new DriveArchive(this, settings, new DriveApi(token)).open();
            } catch (Exception e) {
              AppLog.e(this, "Archiv beim Verbinden nicht geöffnet", e);
              archiveMsg = " · Archiv: " + e.getMessage();
            }
            UploadWorker.startNow(this);
            final String am = archiveMsg;
            runOnUiThread(
                () -> {
                  refreshDrive();
                  refreshArchive();
                  Ui.toast(this, "Google Drive verbunden" + am);
                });
          } catch (Exception e) {
            AppLog.e(this, "Drive-Test fehlgeschlagen", e);
            runOnUiThread(
                () ->
                    setAuthError(
                        "Anmeldung ok, aber Drive antwortet nicht: "
                            + e.getMessage()
                            + " Ist die Google Drive API im Cloud-Projekt aktiviert?"));
          }
        });
  }

  private void showAuthError(Exception e) {
    AppLog.e(this, "Google-Anmeldung fehlgeschlagen", e);
    String msg;
    if (e instanceof ApiException) {
      int code = ((ApiException) e).getStatusCode();
      switch (code) {
        case 10: // DEVELOPER_ERROR
          msg =
              "Google kennt die App nicht (Code 10). In der Google Cloud Console fehlt der"
                  + " Android-Client, oder Paketname (de.papernest.drive) bzw. SHA-1 stimmen nicht."
                  + " Den SHA-1 findest du in den Release-Notizen auf GitHub.";
          break;
        case 16: // CANCELED
          msg = "Anmeldung abgebrochen (Code 16).";
          break;
        case 7: // NETWORK_ERROR
          msg = "Keine Internetverbindung (Code 7).";
          break;
        case 17: // API_NOT_CONNECTED
          msg = "Google Play-Dienste nicht verfügbar oder veraltet (Code 17).";
          break;
        default:
          msg = "Google meldet Code " + code + ": " + e.getMessage();
      }
    } else {
      msg = e.getMessage() == null ? e.toString() : e.getMessage();
    }
    setAuthError(msg);
  }

  /** Fehler merken und anzeigen (bleibt auch nach dem Zurueckkehren zur Seite sichtbar). */
  private void setAuthError(String msg) {
    settings.setLastAuthError(msg);
    AppLog.i(this, "Anmeldung: " + msg);
    refreshDrive();
  }

  // ---------------------------------------------------------------- Archiv

  private void refreshArchive() {
    if (archiveInfo == null || profileBox == null) return; // andere Unterseite
    ArchiveConfig c = settings.archive();
    archiveInfo.setText(
        "Archiv-ID: "
            + c.id.substring(0, 8)
            + "…\n"
            + c.profiles.size()
            + " Profile · "
            + c.categories.size()
            + " Ordner · "
            + c.rules.size()
            + " Regeln · "
            + c.types.size()
            + " Dokumenttypen\n"
            + pairingText());
    profileBox.removeAllViews();
    profileFields.clear();
    profileBox.addView(
        Ui.label(this, "Profile (" + c.profiles.size() + " von " + ArchiveConfig.MAX_PROFILES + ")"));
    for (int i = 0; i < c.profiles.size(); i++) {
      final int index = i;
      ArchiveConfig.Item it = c.profiles.get(i);
      LinearLayout row = Ui.row(this);
      EditText e = Ui.edit(this, it.name, "Name");
      if (it.hidden) e.setHint("ausgeblendet");
      row.addView(e, Ui.weight(1));
      MaterialButton minus = Ui.outlineButton(this, "−", v -> confirmRemoveProfile(index));
      minus.setTextSize(20);
      minus.setMinWidth(Ui.dp(this, 52));
      minus.setContentDescription("Profil " + it.name + " löschen");
      Ui.enable(minus, c.profiles.size() > 1);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.leftMargin = Ui.dp(this, 8);
      row.addView(minus, lp);
      profileBox.addView(row);
      profileFields.add(e);
    }
    MaterialButton plus =
        Ui.outlineButton(this, "+  Profil hinzufügen", v -> addProfileDialog());
    Ui.enable(plus, c.profiles.size() < ArchiveConfig.MAX_PROFILES);
    profileBox.addView(plus, Ui.margins(this, 4, 0));
  }

  /** Getippte Namen uebernehmen (damit + und − keine ungespeicherten Umbenennungen verwerfen). */
  private boolean applyProfileNames(ArchiveConfig c) {
    try {
      for (int i = 0; i < c.profiles.size() && i < profileFields.size(); i++) {
        c.renameProfile(i, profileFields.get(i).getText().toString());
      }
      return true;
    } catch (ArchiveConfig.InvalidException e) {
      Ui.toast(this, e.getMessage());
      return false;
    }
  }

  private void addProfileDialog() {
    ArchiveConfig c = settings.archive();
    if (!applyProfileNames(c)) return;
    EditText name = Ui.edit(this, "", "z. B. Alex");
    LinearLayout wrap = Ui.column(this, 20);
    wrap.addView(name);
    new AlertDialog.Builder(this)
        .setTitle("Profil hinzufügen")
        .setMessage(
            settings.profileFolders()
                ? "Für das Profil wird beim ersten Dokument ein eigener Ordner angelegt."
                : "Profilordner sind ausgeschaltet: Das Profil steht nur in den Angaben des Dokuments.")
        .setView(wrap)
        .setPositiveButton(
            "Hinzufügen",
            (d, w) -> {
              try {
                c.addProfile(name.getText().toString());
                c.validate();
              } catch (ArchiveConfig.InvalidException e) {
                Ui.toast(this, e.getMessage());
                return;
              }
              settings.saveArchiveEdited(c);
              refreshArchive();
              syncArchiveInBackground(this, settings, "Profil hinzugefügt");
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void confirmRemoveProfile(int index) {
    ArchiveConfig c = settings.archive();
    if (!applyProfileNames(c)) return;
    if (index >= c.profiles.size()) return;
    ArchiveConfig.Item it = c.profiles.get(index);
    int waiting = 0;
    for (DocRecord d : Store.all(this)) {
      if (!d.isUploaded() && it.id.equals(d.profileId)) waiting++;
    }
    String msg =
        "Das Profil verschwindet aus der Auswahl. Ordner und Dokumente in "
            + settings.targetName()
            + " bleiben unverändert.";
    if (waiting > 0) {
      msg += "\n\n" + waiting + " noch nicht übertragene(s) Dokument(e) dieses Profils werden dem ersten verbleibenden Profil zugeordnet.";
    }
    new AlertDialog.Builder(this)
        .setTitle("Profil „" + it.name + "“ löschen?")
        .setMessage(msg)
        .setPositiveButton(
            "Löschen",
            (d, w) -> {
              try {
                ArchiveConfig.remove(c.profiles, index);
                c.validate();
              } catch (ArchiveConfig.InvalidException e) {
                Ui.toast(this, e.getMessage());
                return;
              }
              settings.saveArchiveEdited(c);
              ArchiveConfig.Item target = ArchiveConfig.visible(c.profiles, null).get(0);
              for (DocRecord doc : Store.all(this)) {
                if (!doc.isUploaded() && it.id.equals(doc.profileId)) {
                  doc.profileId = target.id;
                  doc.profile = target.name;
                  Store.put(this, doc);
                }
              }
              if (it.id.equals(settings.lastProfileId())) settings.setLastProfileId(target.id);
              refreshArchive();
              syncArchiveInBackground(this, settings, "Profil „" + it.name + "“ gelöscht");
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void saveProfiles() {
    ArchiveConfig c = settings.archive();
    try {
      for (int i = 0; i < c.profiles.size() && i < profileFields.size(); i++) {
        c.renameProfile(i, profileFields.get(i).getText().toString());
      }
      ArchiveConfig.parse(c.toJson()); // gleiche Pruefung wie beim Original
    } catch (ArchiveConfig.InvalidException e) {
      Ui.toast(this, e.getMessage());
      return;
    }
    settings.saveArchiveEdited(c);
    refreshArchive();
    syncArchiveInBackground(this, settings, "Profile gespeichert");
  }

  /** Archiv.json aus den aktiven Speicherorten lesen (bzw. anlegen) und lokal uebernehmen. */
  private void reloadArchive(boolean quiet) {
    if (!quiet && archiveInfo != null) archiveInfo.setText("Archiv wird geprüft…");
    io.execute(
        () -> {
          String m = syncTargets(this, settings);
          runOnUiThread(
              () -> {
                refreshArchive();
                refreshNas();
                if (!quiet || !m.isEmpty()) Ui.toast(this, m.isEmpty() ? "Archiv abgeglichen" : m);
              });
        });
  }

  /**
   * Archiv.json und Regeln mit allen aktiven Speicherorten abgleichen (nicht im UI-Thread).
   *
   * @return leer, wenn alles geklappt hat, sonst die Probleme
   */
  static String syncTargets(android.content.Context ctx, Settings settings) {
    List<String> problems = new java.util.ArrayList<>();
    if (settings.useDrive()) {
      if (!settings.driveConnected()) {
        problems.add("Google Drive nicht verbunden");
      } else {
        try {
          new DriveArchive(ctx, settings, new DriveApi(DriveAuth.tokenBlocking(ctx))).open();
        } catch (ConfigSync.MismatchException e) {
          problems.add("Drive: " + e.getMessage());
        } catch (ArchiveConfig.InvalidException e) {
          problems.add("Drive: Archiv.json fehlerhaft: " + e.getMessage());
        } catch (Exception e) {
          AppLog.e(ctx, "Archiv in Drive prüfen fehlgeschlagen", e);
          problems.add("Drive: " + e.getMessage());
        }
      }
    }
    if (settings.useNas()) {
      if (!settings.nasConfigured()) {
        problems.add("NAS nicht eingerichtet");
      } else {
        try (NasArchive a = new NasArchive(ctx, settings)) {
          a.open();
          settings.setLastNasError("");
        } catch (ConfigSync.MismatchException e) {
          problems.add("NAS: " + e.getMessage());
        } catch (ArchiveConfig.InvalidException e) {
          problems.add("NAS: Archiv.json fehlerhaft: " + e.getMessage());
        } catch (Exception e) {
          AppLog.e(ctx, "Archiv auf dem NAS prüfen fehlgeschlagen", e);
          String msg = Nas.explain(e);
          settings.setLastNasError(msg);
          problems.add("NAS: " + msg);
        }
      }
    }
    return String.join("\n", problems);
  }

  private String pairingText() {
    List<String> parts = new java.util.ArrayList<>();
    if (settings.useDrive()) {
      parts.add(settings.pairedArchiveId(Settings.DRIVE).isEmpty() ? "Drive: noch nicht gekoppelt" : "Drive: gekoppelt");
    }
    if (settings.useNas()) {
      parts.add(settings.pairedArchiveId(Settings.NAS).isEmpty() ? "NAS: noch nicht gekoppelt" : "NAS: gekoppelt");
    }
    return String.join(" · ", parts);
  }

  private void refreshSections() {
    if (driveBox == null || nasBox == null) return; // andere Unterseite
    driveBox.setVisibility(settings.useDrive() ? android.view.View.VISIBLE : android.view.View.GONE);
    nasBox.setVisibility(settings.useNas() ? android.view.View.VISIBLE : android.view.View.GONE);
  }

  private void refreshNas() {
    if (nasStatus == null) return;
    if (!settings.nasConfigured()) {
      nasStatus.setText("Noch nicht eingerichtet.");
      return;
    }
    String err = settings.lastNasError();
    String where = "smb://" + settings.nasHost() + "/" + settings.nasShare();
    nasStatus.setText(err.isEmpty() ? where : where + "\nLetzter Versuch: " + err);
  }

  private void saveAndTestNas() {
    String host = nasHost.getText().toString().trim();
    String share = nasShare.getText().toString().trim();
    String user = nasUser.getText().toString().trim();
    String pass = nasPassword.getText().toString();
    if (pass.isEmpty()) pass = settings.nasPassword();
    if (host.isEmpty() || share.isEmpty()) {
      Ui.toast(this, "Adresse und Freigabe angeben.");
      return;
    }
    settings.setNas(host, share, user, pass);
    nasPassword.setText("");
    nasPassword.setHint(pass.isEmpty() ? "" : "gespeichert – leer lassen = unverändert");
    nasStatus.setText("Verbindung wird geprüft…");
    io.execute(
        () -> {
          String msg;
          try (NasArchive a = new NasArchive(this, settings)) {
            a.open();
            settings.setLastNasError("");
            msg = "NAS verbunden: " + a.nas().baseUrl();
            AppLog.i(this, msg);
            UploadWorker.startNow(this);
          } catch (ConfigSync.MismatchException e) {
            msg = "Verbunden, aber: " + e.getMessage();
          } catch (Exception e) {
            AppLog.e(this, "NAS-Test fehlgeschlagen", e);
            msg = Nas.explain(e);
            settings.setLastNasError(msg);
          }
          final String m = msg;
          runOnUiThread(
              () -> {
                refreshNas();
                refreshArchive();
                Ui.toast(this, m);
              });
        });
  }

  /** Archiv.json in einem Speicherort durch die lokale ersetzen (alte bleibt als Sicherung). */
  private void confirmReplace() {
    List<String> labels = new java.util.ArrayList<>();
    List<String> targets = new java.util.ArrayList<>();
    if (settings.useDrive() && settings.driveConnected()) {
      labels.add("In Google Drive ersetzen");
      targets.add(Settings.DRIVE);
    }
    if (settings.useNas() && settings.nasConfigured()) {
      labels.add("Auf dem NAS ersetzen");
      targets.add(Settings.NAS);
    }
    if (targets.isEmpty()) {
      Ui.toast(this, "Kein Speicherort verbunden.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Archiv ersetzen")
        .setItems(
            labels.toArray(new String[0]),
            (d, which) ->
                new AlertDialog.Builder(this)
                    .setTitle(labels.get(which) + "?")
                    .setMessage(
                        "Die Archiv.json dort wird durch die Kategorien, Typen und Profile dieser App"
                            + " ersetzt. Die alte Datei bleibt als „Archiv.json.alt-Datum“ daneben"
                            + " liegen. Vorhandene Ordner und Dokumente bleiben unverändert.")
                    .setPositiveButton("Ersetzen", (d2, w2) -> replaceIn(targets.get(which)))
                    .setNegativeButton("Abbrechen", null)
                    .show())
        .show();
  }

  private void replaceIn(String target) {
    io.execute(
        () -> {
          String msg;
          try {
            if (Settings.NAS.equals(target)) {
              try (NasArchive a = new NasArchive(this, settings)) {
                a.replaceConfig();
              }
            } else {
              new DriveArchive(this, settings, new DriveApi(DriveAuth.tokenBlocking(this))).replaceConfig();
            }
            msg = "Archiv.json ersetzt";
            UploadWorker.startNow(this);
          } catch (Exception e) {
            AppLog.e(this, "Archiv ersetzen fehlgeschlagen", e);
            msg = "Ersetzen fehlgeschlagen: " + (Settings.NAS.equals(target) ? Nas.explain(e) : e.getMessage());
          }
          final String m = msg;
          runOnUiThread(
              () -> {
                refreshArchive();
                Ui.toast(this, m);
              });
        });
  }

  private void confirmRepair() {
    new AlertDialog.Builder(this)
        .setTitle("Archiv neu koppeln?")
        .setMessage(
            "Die App übernimmt die Archiv.json aus dem Speicherort (oder legt dort eine an). Bei"
                + " „Google Drive und NAS“ gilt die aus Drive. Wartende Scans werden über die Namen"
                + " von Profil und Kategorie zugeordnet.")
        .setPositiveButton(
            "Neu koppeln",
            (d, w) -> {
              settings.setPairedArchiveId(Settings.DRIVE, "");
              settings.setPairedArchiveId(Settings.NAS, "");
              settings.clearFolderCache();
              reloadArchive(false);
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private android.view.View rulebookButton() {
    return Ui.outlineButton(
        this,
        "Standardregelwerk ansehen und anpassen",
        v -> startActivity(new android.content.Intent(this, RulebookActivity.class)));
  }

  private void showRules() {
    SenderRules r = settings.rules();
    ArchiveConfig c = settings.archive();
    if (r.size() == 0) {
      showText(
          "Gelernte Zuordnungen",
          "Noch keine. Sobald du ein Dokument mit Absender speicherst, merkt sich die App,"
              + " wohin Dokumente dieses Absenders gehören, und schlägt das beim nächsten Mal vor.");
      return;
    }
    StringBuilder sb = new StringBuilder();
    for (SenderRules.Rule rule : r.all().values()) {
      ArchiveConfig.Item p = ArchiveConfig.byId(c.profiles, rule.profileId);
      ArchiveConfig.Item k = ArchiveConfig.byId(c.categories, rule.categoryId);
      ArchiveConfig.Item t = ArchiveConfig.byId(c.types, rule.typeId);
      sb.append("• ")
          .append(rule.name)
          .append("\n   ")
          .append(p != null ? p.name : "?")
          .append(" · ")
          .append(k != null ? c.displayPath(k) : "?")
          .append(" · ")
          .append(t != null ? t.name : "?")
          .append(" (")
          .append(rule.count)
          .append("×)\n");
    }
    boolean head = false;
    for (java.util.Map.Entry<String, SenderRules.Rule> e : r.allKinds().entrySet()) {
      SenderRules.Rule rule = e.getValue();
      if (SenderRules.ANY.equals(rule.name)) continue;
      ArchiveConfig.Item k = ArchiveConfig.byId(c.categories, rule.categoryId);
      if (!head) sb.append("\nJE DOKUMENTART\n");
      head = true;
      sb.append("• ")
          .append(rule.name)
          .append(" · ")
          .append(e.getKey().substring(e.getKey().indexOf('|') + 1))
          .append("\n   ")
          .append(k != null ? c.displayPath(k) : "?");
      if (!rule.subject.isEmpty()) sb.append("\n   Betreff: ").append(rule.subject);
      sb.append('\n');
    }
    TextView tv = Ui.text(this, sb.toString(), 13);
    tv.setTextIsSelectable(true);
    int pad = Ui.dp(this, 16);
    tv.setPadding(pad, pad, pad, pad);
    ScrollView sv = new ScrollView(this);
    sv.addView(tv);
    new AlertDialog.Builder(this)
        .setTitle("Gelernte Zuordnungen (" + r.size() + ")")
        .setView(sv)
        .setPositiveButton("Schließen", null)
        .show();
  }

  private void showArchiveItems() {
    ArchiveConfig c = settings.archive();
    StringBuilder sb = new StringBuilder();
    sb.append("PROFILE\n");
    for (ArchiveConfig.Item it : c.profiles) sb.append("• ").append(it.name).append("\n   ").append(it.id).append('\n');
    sb.append("\nORDNER\n");
    for (ArchiveConfig.Node n : c.tree()) {
      ArchiveConfig.Item it = n.item;
      for (int i = 0; i < n.depth; i++) sb.append("   ");
      sb.append("• ").append(it.name).append(it.course ? " (mit Kurs-Unterordner)" : "").append("\n");
      for (int i = 0; i < n.depth; i++) sb.append("   ");
      sb.append("   ").append(it.id).append('\n');
    }
    sb.append("\nREGELN (").append(c.rules.size()).append(")\n");
    for (FilingRules.Rule r : FilingRules.all(c)) sb.append("• ").append(FilingRules.describe(c, r)).append('\n');
    sb.append("\nDOKUMENTTYPEN\n");
    for (ArchiveConfig.Item it : c.types) {
      sb.append("• ").append(it.name);
      if (!it.extra.isEmpty()) sb.append(" · Felder: ").append(String.join(", ", it.extra));
      sb.append("\n   ").append(it.id).append('\n');
    }
    showText("Archiv-Einträge", sb.toString());
  }

  /**
   * Eigene Archiv-Aenderungen gleich in die Speicherorte bringen (mit Zusammenfuehren). Ohne
   * Verbindung passiert das beim naechsten Upload.
   */
  static void syncArchiveInBackground(android.content.Context any, Settings settings, String doneText) {
    android.content.Context app = any.getApplicationContext();
    android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    new Thread(
            () -> {
              String problems = syncTargets(app, settings);
              String m =
                  problems.isEmpty()
                      ? doneText + ", Archiv.json in " + settings.targetName() + " aktualisiert"
                      : doneText + " (lokal). Abgleich folgt: " + problems;
              main.post(() -> Ui.toast(app, m));
            })
        .start();
  }

  private void shareLog() {
    try {
      java.io.File f = AppLog.exportFile(this);
      android.net.Uri uri =
          androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", f);
      Intent i = new Intent(Intent.ACTION_SEND);
      i.setType("text/plain");
      i.putExtra(Intent.EXTRA_STREAM, uri);
      i.putExtra(Intent.EXTRA_SUBJECT, "PaperOtter Geräteprotokoll");
      i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      startActivity(Intent.createChooser(i, "Protokoll teilen"));
    } catch (Exception e) {
      Ui.toast(this, "Protokoll konnte nicht geteilt werden: " + e.getMessage());
    }
  }

  // ---------------------------------------------------------------- Texte

  private void showText(String title, String text) {
    TextView t = Ui.text(this, text, 12);
    t.setTextIsSelectable(true);
    int p = Ui.dp(this, 16);
    t.setPadding(p, p, p, p);
    ScrollView sv = new ScrollView(this);
    sv.addView(t);
    new AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("Schließen", null).show();
  }

  private String licenses() {
    return "PaperOtter nutzt:\n\n"
        + "• MakeACopy (Christian Kierdorf): Modell DocQuadNet-256, NCNN-Anbindung und Java-Code für Ecken"
        + "erkennung und Kantenfeinjustierung. Apache License 2.0. https://github.com/egdels/makeacopy\n"
        + "• NCNN (Tencent), BSD-3-Clause-Lizenz\n"
        + "• PdfBox-Android (Tom Roush, Apache PDFBox), Apache License 2.0\n"
        + "• Tesseract OCR und Tesseract4Android (Robert Theis, Adaptech s.r.o.), Apache License 2.0;"
        + " Sprachdaten tessdata_fast und tessdata_best (Deutsch, Englisch), Apache License 2.0\n"
        + "• jcifs-ng (NAS-Zugriff über SMB), GNU Lesser General Public License 2.1,"
        + " https://github.com/AgNO3/jcifs-ng; BouncyCastle und SLF4J, MIT-Lizenz\n"
        + "• Google Play Services (nur Google-Anmeldung), AndroidX/CameraX\n"
        + "• Symbole der unteren Leiste aus Material Icons (Google), Apache License 2.0\n\n"
        + "----- MakeACopy NOTICE -----\n"
        + asset("licenses/MakeACopy-NOTICE.txt")
        + "\n\n----- Apache License 2.0 -----\n"
        + asset("licenses/MakeACopy-LICENSE.txt")
        + "\n\n----- NCNN -----\n"
        + asset("licenses/NCNN-LICENSE.txt")
        + "\n\n----- Tesseract4Android -----\n"
        + asset("licenses/Tesseract-LICENSE.txt");
  }

  private String asset(String path) {
    try (InputStream in = getAssets().open(path)) {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
      return bos.toString("UTF-8");
    } catch (Exception e) {
      return "(nicht gefunden)";
    }
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.shutdown();
  }
}
