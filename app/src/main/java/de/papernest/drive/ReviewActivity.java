package de.papernest.drive;

import android.app.DatePickerDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dokument pruefen: Seiten, erkannter Text und die Angaben fuer die Ablage. Danach wird das PDF
 * erzeugt und fuer den Upload zu Google Drive vorgemerkt.
 */
public class ReviewActivity extends AppCompatActivity {

  public static final String EXTRA_PAGES = "pages";
  public static final String EXTRA_PDF = "pdf";
  /** Weitere Dokumente, die danach geprueft werden (Stapel-Scan, mehrere PDFs). */
  public static final String EXTRA_QUEUE = "queue";
  public static final String QUEUE_PDF = "pdf:";
  public static final String QUEUE_PAGES = "pages:";
  /** Drive-ID des Originals (Eingang / nicht erfasst): kommt nach dem Ablegen in den Papierkorb. */
  public static final String EXTRA_SOURCE_DRIVE = "source_drive";
  /** Ordner des Originals in Drive (nur "Nicht erfasst"): ID und Pfad, Ablage bleibt dort. */
  public static final String EXTRA_SOURCE_FOLDER_ID = "source_folder_id";
  public static final String EXTRA_SOURCE_FOLDER_PATH = "source_folder_path";
  private static final char SEP = '\u001F';

  /** Wie queuePdf, zusaetzlich mit dem bisherigen Drive-Ordner (bleibt als Ablageort). */
  public static String queuePdf(
      String path, String sourceDriveId, String folderId, String folderPath) {
    String base = queuePdf(path, sourceDriveId);
    if (folderId == null || folderId.isEmpty()) return base;
    return base + SEP + folderId + SEP + (folderPath == null ? "" : folderPath);
  }

  /** Warteschlangen-Eintrag fuer ein PDF, optional mit Drive-Original. */
  public static String queuePdf(String path, String sourceDriveId) {
    return QUEUE_PDF + path + (sourceDriveId == null || sourceDriveId.isEmpty() ? "" : "|" + sourceDriveId);
  }

  /** Startet die Pruefung fuer den ersten Eintrag; die restlichen folgen nacheinander. */
  public static void startQueue(android.content.Context ctx, ArrayList<String> queue) {
    if (queue == null || queue.isEmpty()) return;
    String first = queue.get(0);
    ArrayList<String> rest = new ArrayList<>(queue.subList(1, queue.size()));
    android.content.Intent i = new android.content.Intent(ctx, ReviewActivity.class);
    if (first.startsWith(QUEUE_PDF)) {
      String v = first.substring(QUEUE_PDF.length());
      String[] parts = v.split(String.valueOf(SEP), -1);
      if (parts.length >= 3) {
        i.putExtra(EXTRA_SOURCE_FOLDER_ID, parts[1]);
        i.putExtra(EXTRA_SOURCE_FOLDER_PATH, parts[2]);
        v = parts[0];
      }
      int bar = v.lastIndexOf('|');
      if (bar > 0) {
        i.putExtra(EXTRA_SOURCE_DRIVE, v.substring(bar + 1));
        v = v.substring(0, bar);
      }
      i.putExtra(EXTRA_PDF, v);
    } else {
      ArrayList<String> pages = new ArrayList<>();
      for (String p : first.substring(QUEUE_PAGES.length()).split("\\|")) if (!p.isEmpty()) pages.add(p);
      i.putStringArrayListExtra(EXTRA_PAGES, pages);
    }
    i.putStringArrayListExtra(EXTRA_QUEUE, rest);
    ctx.startActivity(i);
  }

  private ArrayList<String> queue = new ArrayList<>();

  /** Fertig mit diesem Dokument: naechstes aus der Warteschlange oeffnen. */
  private void finishAndContinue() {
    if (queue != null && !queue.isEmpty()) {
      Ui.toast(this, "Nächstes Dokument (" + queue.size() + " übrig)");
      startQueue(this, queue);
    }
    finish();
  }
  public static final String EXTRA_EDIT_ID = "edit_id";

  private final ExecutorService worker = Executors.newSingleThreadExecutor();

  private Settings settings;
  private final List<File> pageFiles = new ArrayList<>();
  private final List<Ocr.PageText> texts = new ArrayList<>();
  private File importedPdf;
  private String sourceDriveId = "";
  /** Bisheriger Ordner des Originals in Drive (nur bei "Nicht erfasst"). */
  private String sourceFolderId = "";
  private String sourceFolderPath = "";
  /** Am bisherigen Ort lassen (Schalter). */
  private boolean keepPlace;
  /** Ordner im Ablage-Profil, der dem bisherigen Ort entspricht (-1 = keiner gefunden). */
  private int keepIndex = -1;
  /** Was Regeln/Gelerntes vorschlagen wuerden (fuer den Hinweis). */
  private int suggestedIndex = -1;
  private String suggestedReason = "";
  private androidx.appcompat.widget.SwitchCompat keepSwitch;
  private TextView keepHint;
  private MaterialButton keepMoveButton;
  private boolean keepUpdating;
  private DocRecord editing;
  private String fullText = "";
  private boolean analysisDone;
  private boolean saving;

  private TextView status;
  private TextView hints;
  private LinearLayout thumbs;
  private Spinner profileSpinner;
  /** Gewaehlter Ordner (Index in categoryItems). */
  private int categoryIndex;
  /** Karte "Ordner": voller Pfad und warum; antippen zum Aendern. */
  private TextView folderPath;
  private TextView folderReason;
  private String suggestionReason = "";
  /** Regel, die den Vorschlag gemacht hat (null = keine). */
  private FilingRules.Rule matchedRule;
  /** Absender, wie er im Text erkannt wurde (fuer Kurznamen). */
  private String detectedSender = "";
  /** Letzte Auswertung des Textes (null = noch keine). */
  private Classifier.Result recognized;
  private String suggestedSubject = "";
  /** "Nur dieses Mal": diese Ablage nicht merken. */
  private boolean learnFiling = true;
  private Spinner typeSpinner;
  private EditText dateField;
  private HorizontalScrollView dateChipsScroll;
  private LinearLayout itemChips;
  private HorizontalScrollView itemChipsScroll;
  /** Erkannter Typ, den es im Ablage-Profil noch nicht gibt, oder null. */
  private ArchiveConfig.Item newType;
  private LinearLayout dateChips;
  /** Vom Text erkanntes Datum (zum Lernen, wenn es von Hand geaendert wird). */
  private LocalDate detectedDate;
  private EditText senderField;
  private AutoCompleteTextView subjectField;
  private TextView senderLabel;
  private TextView subjectLabel;
  private TextView slotLabel;
  private EditText slotField;
  private String slotKey = "reference"; // amount, course oder reference (wie im Original)
  private final Map<String, String> slotValues = new HashMap<>();
  private LinearLayout advanced;
  private ScrollView scroll;
  private LinearLayout column;
  /** Seltener gebrauchte Angaben, eingeklappt. */
  private LinearLayout more;
  private MaterialButton moreToggle;
  private LinearLayout slotBox;
  private LinearLayout courseBox;
  private MaterialButton autoNameButton;
  private TextView folderLabel;
  private TextView dateLabel;
  /** Was noch zu pruefen ist, ueber dem Speichern-Knopf. */
  private TextView doubtView;
  /** Felder, bei denen die App geraten hat: Feld -> warum. */
  private final Map<String, String> doubts = new LinkedHashMap<>();
  /** Gerade traegt die App selbst etwas ein (dann keine Markierung loeschen). */
  private boolean filling;
  private LinearLayout picksPanel;
  private final Map<String, String> extraValues = new LinkedHashMap<>();
  private final Map<String, EditText> extraFields = new LinkedHashMap<>();
  private EditText fileNameField;
  private boolean manualName;
  private boolean settingNameAuto;
  private ArchiveConfig config;
  // Sichtbare Eintraege der Archiv.json (ausgeblendete nur, wenn das Dokument sie schon nutzt)
  private List<ArchiveConfig.Item> profileItems;
  private List<ArchiveConfig.Item> categoryItems;
  private List<ArchiveConfig.Item> typeItems;
  /** Kurze Erklaerung unter dem Feld Betrag/Kurs/Referenz. */
  private TextView slotHelp;
  private MaterialButton saveButton;
  private EditText dueField;
  private Spinner stateSpinner;
  private androidx.appcompat.widget.SwitchCompat taxSwitch;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    settings = new Settings(this);
    config = settings.archive();

    ArrayList<String> pagePaths = getIntent().getStringArrayListExtra(EXTRA_PAGES);
    String pdfPath = getIntent().getStringExtra(EXTRA_PDF);
    String editId = getIntent().getStringExtra(EXTRA_EDIT_ID);
    ArrayList<String> q = getIntent().getStringArrayListExtra(EXTRA_QUEUE);
    if (q != null) queue = q;
    if (pagePaths != null) {
      for (String p : pagePaths) {
        pageFiles.add(new File(p));
        texts.add(null);
      }
    } else if (pdfPath != null) {
      importedPdf = new File(pdfPath);
      String src = getIntent().getStringExtra(EXTRA_SOURCE_DRIVE);
      if (src != null) sourceDriveId = src;
      String fid = getIntent().getStringExtra(EXTRA_SOURCE_FOLDER_ID);
      if (fid != null && !fid.isEmpty() && !sourceDriveId.isEmpty()) {
        sourceFolderId = fid;
        String fp = getIntent().getStringExtra(EXTRA_SOURCE_FOLDER_PATH);
        sourceFolderPath = fp == null ? "" : fp;
        keepPlace = true;
      }
    } else if (editId != null) {
      editing = Store.get(this, editId);
      if (editing == null) {
        finish();
        return;
      }
    }

    setTitle(
        editing != null
            ? "Angaben bearbeiten"
            : queue.isEmpty() ? "Dokument prüfen" : "Dokument prüfen (" + queue.size() + " folgen)");
    profileItems = ArchiveConfig.visible(config.profiles, editing != null ? editing.profileId : null);
    categoryItems = config.selectableCategories(editing != null ? editing.categoryId : null);
    typeItems = ArchiveConfig.visible(config.types, editing != null ? editing.typeId : null);
    buildUi();

    if (editing != null) {
      fillFromRecord(editing);
      fullText = Store.readText(editing.textPath);
      analysisDone = true;
      status.setText(editing.pages + " Seite(n) · " + editing.statusLabel());
      Ui.enable(saveButton, true);
    } else {
      startAnalysis();
    }

    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                confirmDiscard();
              }
            });
  }

  // ------------------------------------------------------------------ Oberflaeche

  /**
   * Aufbau: oben die Seiten, darunter nur, was jedes Dokument braucht (Ordner, Name, Datum,
   * Absender, Betreff). Der Rest steckt hinter "Mehr Angaben". Die Leiste mit "Speichern" bleibt
   * unten immer sichtbar.
   */
  private void buildUi() {
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    scroll = new ScrollView(this);
    LinearLayout col = Ui.column(this, 16);
    column = col;
    // Beim Oeffnen soll kein Textfeld ausgewaehlt sein (sonst springt die Tastatur auf)
    col.setFocusable(true);
    col.setFocusableInTouchMode(true);
    scroll.addView(col);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

    status = Ui.text(this, "Lokale Erkennung…", 14);
    status.setTextColor(Ui.secondaryText(this));
    col.addView(status);

    if (!pageFiles.isEmpty()) {
      HorizontalScrollView hs = new HorizontalScrollView(this);
      thumbs = Ui.row(this);
      hs.addView(thumbs);
      col.addView(hs, Ui.margins(this, 4, 0));
      refreshThumbs();
      TextView tip = Ui.text(this, "Seite antippen: verschieben, drehen, löschen", 12);
      tip.setTextColor(Ui.secondaryText(this));
      col.addView(tip);
    }

    if (importedPdf != null) {
      col.addView(
          Ui.outlineButton(
              this,
              "PDF ansehen",
              v -> PdfViewerActivity.show(this, importedPdf, importedPdf.getName(), null)),
          Ui.margins(this, 4, 0));
      if (!sourceDriveId.isEmpty()) {
        col.addView(
            help(
                "Aus Google Drive aufgenommen: Nach dem Ablegen kommt das Original in den Papierkorb"
                    + " von Drive (30 Tage wiederherstellbar)."));
      }
    }

    hints = Ui.text(this, "", 14);
    hints.setTextColor(Ui.warning(this));
    hints.setVisibility(View.GONE);
    col.addView(hints, Ui.margins(this, 8, 0));

    if (!sourceFolderId.isEmpty()) {
      LinearLayout keepCard = Ui.card(this, Ui.cardBackground(this));
      TextView where =
          Ui.text(
              this,
              "📍 Liegt in Google Drive unter: "
                  + (sourceFolderPath.isEmpty() ? "(Zielordner)" : sourceFolderPath.replace(" / ", " › ")),
              14);
      keepCard.addView(where);
      keepSwitch = new androidx.appcompat.widget.SwitchCompat(this);
      keepSwitch.setText("Am bisherigen Ort lassen");
      keepSwitch.setChecked(keepPlace);
      keepSwitch.setMinHeight(Ui.dp(this, 48));
      keepSwitch.setOnCheckedChangeListener((b, on) -> setKeepPlace(on));
      keepCard.addView(keepSwitch);
      keepHint = Ui.text(this, "", 13);
      keepHint.setTextColor(Ui.accent(this));
      keepHint.setVisibility(View.GONE);
      keepCard.addView(keepHint);
      keepMoveButton =
          Ui.outlineButton(this, "Stattdessen dorthin verschieben", v -> keepSwitch.setChecked(false));
      keepMoveButton.setVisibility(View.GONE);
      keepCard.addView(keepMoveButton, Ui.margins(this, 4, 0));
      col.addView(keepCard, Ui.margins(this, 8, 0));
    }

    int lastProfile = Math.max(0, ArchiveConfig.indexOf(profileItems, settings.lastProfileId()));
    profileSpinner = Ui.spinner(this, ArchiveConfig.names(profileItems), lastProfile);
    // Mit Profilordnern bestimmt das Profil den Ort, sonst steht es unter "Mehr Angaben"
    boolean chooseProfile = profileItems.size() > 1;
    if (chooseProfile && settings.profileFolders()) {
      col.addView(Ui.label(this, "Ablegen unter"));
      col.addView(profileSpinner);
    }

    folderLabel = Ui.label(this, "Ordner");
    col.addView(folderLabel);
    LinearLayout folderCard = Ui.card(this, Ui.cardBackground(this));
    int fp = Ui.dp(this, 12);
    folderCard.setPadding(fp, Ui.dp(this, 10), fp, Ui.dp(this, 10));
    folderPath = Ui.text(this, "", 16);
    folderPath.setTextColor(Ui.primaryText(this));
    folderCard.addView(folderPath);
    folderReason = Ui.text(this, "", 12);
    folderReason.setTextColor(Ui.secondaryText(this));
    folderCard.addView(folderReason);
    folderCard.setOnClickListener(v -> pickCategory());
    col.addView(folderCard, Ui.margins(this, 2, 0));

    // Kurs (nur bei Ordnern mit Kurs-Unterordnern): gehoert dann zum Ordner
    courseBox = Ui.column(this, 0);
    col.addView(courseBox);

    col.addView(Ui.label(this, "Dateiname"));
    fileNameField = Ui.edit(this, "", "Dateiname · .pdf");
    Ui.wrap(fileNameField, 4);
    col.addView(fileNameField);
    fileNameField.addTextChangedListener(
        Ui.onChange(
            () -> {
              if (!settingNameAuto && fileNameField.hasFocus()) setManualName(true);
            }));
    autoNameButton =
        Ui.outlineButton(
            this,
            "Wieder automatisch benennen",
            v -> {
              setManualName(false);
              updateFileName();
            });
    autoNameButton.setVisibility(View.GONE);
    col.addView(autoNameButton, Ui.matchWrap());

    dateLabel = Ui.label(this, "Datum");
    col.addView(dateLabel);
    LinearLayout dateRow = Ui.row(this);
    dateField = Ui.edit(this, LocalDate.now().toString(), "JJJJ-MM-TT");
    makeDatePicker(dateField);
    dateRow.addView(dateField, Ui.weight(1));
    MaterialButton todayButton =
        Ui.outlineButton(this, "Heute", v -> dateField.setText(LocalDate.now().toString()));
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
    tlp.leftMargin = Ui.dp(this, 8);
    dateRow.addView(todayButton, tlp);
    col.addView(dateRow);
    // Weitere Daten aus dem Text zum Antippen (falls das erkannte nicht stimmt)
    dateChipsScroll = new HorizontalScrollView(this);
    dateChipsScroll.setHorizontalScrollBarEnabled(false);
    dateChips = Ui.row(this);
    dateChipsScroll.addView(dateChips);
    dateChipsScroll.setVisibility(View.GONE);
    col.addView(dateChipsScroll, Ui.matchWrap());

    senderLabel = Ui.label(this, "Absender");
    col.addView(senderLabel);
    senderField = Ui.edit(this, "", "z. B. Stadtwerke");
    Ui.wrap(senderField, 3);
    col.addView(senderField);
    // Absender von Hand geaendert: gelernte Zuordnung pruefen, sobald das Feld verlassen wird
    offerLines(
        senderField,
        "Wer hat es geschickt?",
        () -> {
          List<String> names = new ArrayList<>();
          for (String l : LinePicks.sender(fullText)) {
            String n = shortSender(l);
            if (!names.contains(n)) names.add(n);
          }
          return names;
        },
        () -> {
          if (editing != null) return;
          applyFiling(senderField.getText().toString());
          applyKeep();
          updateFormForType();
          updateFileName();
        });

    subjectLabel = Ui.label(this, "Betreff");
    col.addView(subjectLabel);
    subjectField = new AutoCompleteTextView(this);
    subjectField.setThreshold(1);
    subjectField.setHint("z. B. Strom 2026");
    subjectField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    Ui.wrap(subjectField, 3);
    subjectField.setAdapter(
        new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, settings.rememberedSubjects()));
    col.addView(subjectField, Ui.matchWrap());
    itemChipsScroll = new HorizontalScrollView(this);
    itemChipsScroll.setHorizontalScrollBarEnabled(false);
    itemChips = Ui.row(this);
    itemChipsScroll.addView(itemChips);
    itemChipsScroll.setVisibility(View.GONE);
    col.addView(itemChipsScroll, Ui.matchWrap());
    offerLines(
        subjectField,
        "Worum geht es? Kurz in 1–3 Wörtern.",
        () -> {
          List<String> l = new ArrayList<>();
          if (!suggestedSubject.isEmpty()) l.add(suggestedSubject);
          for (String x : LinePicks.subject(fullText)) if (!l.contains(x)) l.add(x);
          return l;
        },
        null);

    moreToggle = Ui.outlineButton(this, "", v -> showMore(more.getVisibility() != View.VISIBLE));
    moreToggle.setMaxLines(3);
    col.addView(moreToggle, Ui.margins(this, 14, 0));
    more = Ui.column(this, 0);
    more.setVisibility(View.GONE);
    col.addView(more);
    buildMore();
    if (chooseProfile && !settings.profileFolders()) {
      more.addView(Ui.label(this, "Gehört zu"), more.indexOfChild(slotBox));
      more.addView(profileSpinner, more.indexOfChild(slotBox));
    }

    root.addView(saveBar(), Ui.matchWrap());

    // Dateiname live aktualisieren
    Runnable upd = this::updateFileName;
    senderField.addTextChangedListener(Ui.onChange(upd));
    subjectField.addTextChangedListener(Ui.onChange(upd));
    dateField.addTextChangedListener(Ui.onChange(upd));
    AdapterView.OnItemSelectedListener sel =
        new AdapterView.OnItemSelectedListener() {
          @Override
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            updateFileName();
          }

          @Override
          public void onNothingSelected(AdapterView<?> p) {}
        };
    AdapterView.OnItemSelectedListener formSel =
        new AdapterView.OnItemSelectedListener() {
          @Override
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            updateFormForType();
            updateFileName();
          }

          @Override
          public void onNothingSelected(AdapterView<?> p) {}
        };
    typeSpinner.setOnItemSelectedListener(formSel);
    profileSpinner.setOnItemSelectedListener(sel);
    setCategory(0);
    updateFormForType();
    updateFileName();
    // Selbst geaendert oder ausgewaehlt: dann ist das Feld geprueft
    senderField.addTextChangedListener(Ui.onChange(() -> checked(Doubts.SENDER)));
    subjectField.addTextChangedListener(Ui.onChange(() -> checked(Doubts.SUBJECT)));
    dateField.addTextChangedListener(Ui.onChange(() -> checked(Doubts.DATE)));
    slotField.addTextChangedListener(
        Ui.onChange(
            () -> {
              if (slotKey.equals("amount")) checked(Doubts.AMOUNT);
            }));
    showMore(editing != null);

    setContentView(root);
  }

  /** Angaben, die man selten braucht. */
  private void buildMore() {
    more.addView(Ui.label(this, "Dokumenttyp"));
    ArchiveConfig.Item general = ArchiveConfig.byName(typeItems, "Allgemeines Dokument");
    typeSpinner =
        Ui.spinner(
            this,
            ArchiveConfig.names(typeItems),
            general != null ? typeItems.indexOf(general) : 0);
    more.addView(typeSpinner);

    // Betrag (Rechnung, Kassenbon) / Kurs (Kategorie mit Unterordner) / Referenz (sonst)
    slotBox = Ui.column(this, 0);
    slotLabel = Ui.label(this, "Referenz");
    slotBox.addView(slotLabel);
    slotHelp = help("");
    slotBox.addView(slotHelp);
    slotField = Ui.edit(this, "", "");
    slotBox.addView(slotField);
    more.addView(slotBox);
    slotField.addTextChangedListener(
        Ui.onChange(
            () -> {
              slotValues.put(slotKey, slotField.getText().toString());
              updateMoreLabel();
              if (slotKey.equals("course")) updateSuggestion();
            }));
    offerLines(
        slotField,
        "Im Text gefunden:",
        () ->
            slotKey.equals("amount")
                ? LinePicks.amount(fullText)
                : slotKey.equals("reference") ? LinePicks.reference(fullText) : new ArrayList<>(),
        null);

    // Frist und Stand (Erinnerung), steuerrelevant
    more.addView(Ui.label(this, "Frist (optional)"));
    dueField = Ui.edit(this, "", "keine – antippen zum Wählen");
    makeDatePicker(dueField);
    more.addView(dueField);
    more.addView(Ui.label(this, "Stand"));
    stateSpinner = Ui.spinner(this, DocRecord.STATE_LABELS, 0);
    more.addView(stateSpinner);
    dueField.addTextChangedListener(
        Ui.onChange(
            () -> {
              // Frist gesetzt: standardmaessig "offen", damit erinnert wird
              if (!dueField.getText().toString().isEmpty() && stateSpinner.getSelectedItemPosition() == 0) {
                stateSpinner.setSelection(1);
              }
              updateMoreLabel();
            }));
    more.addView(help("Bei „Offen“ mit Frist erinnert die App rechtzeitig (Einstellungen → Erinnerung)."));
    taxSwitch = new androidx.appcompat.widget.SwitchCompat(this);
    taxSwitch.setText("Steuerrelevant (für das Steuer-Paket)");
    taxSwitch.setTextSize(15);
    more.addView(taxSwitch, Ui.margins(this, 8, 0));

    // Zusaetzliche Felder je Dokumenttyp aus der Archiv.json ("extra")
    advanced = Ui.column(this, 0);
    more.addView(advanced);

    more.addView(Ui.label(this, "Betreff für später"));
    LinearLayout subjects = Ui.row(this);
    subjects.addView(
        Ui.compact(
            Ui.outlineButton(
                this,
                "Betreff merken",
                v -> {
                  settings.rememberSubject(subjectField.getText().toString());
                  subjectField.setAdapter(
                      new ArrayAdapter<>(
                          this, android.R.layout.simple_dropdown_item_1line, settings.rememberedSubjects()));
                  Ui.toast(this, "Betreff gemerkt");
                })),
        Ui.weight(1));
    LinearLayout.LayoutParams slp = Ui.weight(1);
    slp.leftMargin = Ui.dp(this, 8);
    subjects.addView(
        Ui.compact(Ui.outlineButton(this, "Gemerkte Betreffs", v -> pickRememberedSubject())), slp);
    more.addView(subjects);
    more.addView(
        Ui.outlineButton(this, "Ganzen erkannten Text zeigen", v -> showRecognizedText()),
        Ui.margins(this, 4, 0));
  }

  /** Leiste unten: was noch zu pruefen ist, Verwerfen und Speichern. */
  private View saveBar() {
    LinearLayout bar = Ui.column(this, 0);
    View line = new View(this);
    line.setBackgroundColor(Ui.dark(this) ? 0xFF3A3A3A : 0xFFDDDDDD);
    bar.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1))));
    int p = Ui.dp(this, 16);
    doubtView = Ui.text(this, "", 14);
    doubtView.setTextColor(Ui.warning(this));
    doubtView.setPadding(p, Ui.dp(this, 8), p, 0);
    doubtView.setVisibility(View.GONE);
    doubtView.setOnClickListener(v -> showFirstDoubt());
    bar.addView(doubtView);
    LinearLayout buttons = Ui.row(this);
    buttons.setPadding(p, Ui.dp(this, 4), p, Ui.dp(this, 4));
    buttons.addView(
        Ui.compact(
            Ui.outlineButton(this, editing != null ? "Abbrechen" : "Verwerfen", v -> confirmDiscard())),
        Ui.weight(1));
    saveButton = Ui.button(this, "Speichern", v -> save());
    Ui.enable(saveButton, false);
    LinearLayout.LayoutParams lp = Ui.weight(2);
    lp.leftMargin = Ui.dp(this, 8);
    buttons.addView(saveButton, lp);
    bar.addView(buttons);
    return bar;
  }

  private void setManualName(boolean manual) {
    manualName = manual;
    if (autoNameButton != null) autoNameButton.setVisibility(manual ? View.VISIBLE : View.GONE);
  }

  private void showMore(boolean show) {
    more.setVisibility(show ? View.VISIBLE : View.GONE);
    updateMoreLabel();
  }

  /** Auf dem Knopf steht, was eingeklappt ist: "Rechnung · 49,90 € · Frist 12.01.2027". */
  private void updateMoreLabel() {
    if (moreToggle == null || dueField == null || advanced == null) return;
    List<String> parts = new ArrayList<>();
    parts.add(selectedType().name);
    String slot = slotField.getText().toString().trim();
    if (slotKey.equals("amount")) parts.add(slot.isEmpty() ? "ohne Betrag" : slot);
    LocalDate due = parseDate(dueField.getText().toString());
    if (due != null) parts.add("Frist " + java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").format(due));
    boolean open = more.getVisibility() == View.VISIBLE;
    moreToggle.setText("Mehr Angaben " + (open ? "▴" : "▾") + "\n" + String.join(" · ", parts));
  }

  // ------------------------------------------------------------------ Zeilen aus dem Text antippen

  /**
   * Ist das Feld ausgewaehlt, stehen darunter passende gelesene Zeilen. Antippen uebernimmt sie.
   *
   * @param onLeave wird beim Verlassen des Feldes aufgerufen, oder null
   */
  private void offerLines(
      EditText field, String title, java.util.function.Supplier<List<String>> lines, Runnable onLeave) {
    field.setOnFocusChangeListener(
        (v, hasFocus) -> {
          closePicks();
          if (hasFocus) openPicks(field, title, lines.get());
          else if (onLeave != null) onLeave.run();
        });
  }

  private void closePicks() {
    if (picksPanel != null && picksPanel.getParent() != null) {
      ((android.view.ViewGroup) picksPanel.getParent()).removeView(picksPanel);
    }
    picksPanel = null;
  }

  private void openPicks(EditText field, String title, List<String> lines) {
    String now = field.getText().toString().trim();
    List<String> shown = new ArrayList<>();
    for (String l : lines) if (!l.equalsIgnoreCase(now) && shown.size() < 5) shown.add(l);
    if (shown.isEmpty()) return;
    LinearLayout box = Ui.card(this, Ui.cardBackground(this));
    int side = Ui.dp(this, 12);
    box.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 4));
    TextView head = Ui.text(this, title + " Zeile antippen:", 12);
    head.setTextColor(Ui.secondaryText(this));
    box.addView(head);
    for (String l : shown) {
      TextView t = Ui.text(this, l, 15);
      t.setTextColor(Ui.accent(this));
      t.setSingleLine(true);
      t.setEllipsize(android.text.TextUtils.TruncateAt.END);
      t.setGravity(android.view.Gravity.CENTER_VERTICAL);
      t.setMinHeight(Ui.dp(this, 44));
      t.setOnClickListener(
          v -> {
            field.setText(l);
            leaveField(field);
          });
      box.addView(t, Ui.matchWrap());
    }
    android.view.ViewGroup parent = (android.view.ViewGroup) field.getParent();
    parent.addView(box, parent.indexOfChild(field) + 1, Ui.margins(this, 2, 4));
    picksPanel = box;
    // Warten, bis die Tastatur offen ist, dann Feld und Vorschlaege zusammen zeigen
    field.postDelayed(
        () -> {
          if (picksPanel == box) scrollTo(field);
        },
        350);
  }

  /** Tastatur zu und Feld verlassen. */
  private void leaveField(View field) {
    android.view.inputmethod.InputMethodManager imm =
        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
    if (imm != null) imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
    column.requestFocus();
  }

  private void scrollTo(View v) {
    android.graphics.Rect r = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
    scroll.offsetDescendantRectToMyCoords(v, r);
    scroll.smoothScrollTo(0, Math.max(0, r.top - Ui.dp(this, 40)));
  }

  // ------------------------------------------------------------------ Unsichere Felder

  private void checked(String field) {
    if (filling || doubts.remove(field) == null) return;
    showDoubts();
  }

  /** Labels und Felder einfaerben, bei denen die App nur geraten hat. */
  private void showDoubts() {
    if (doubtView == null) return;
    boolean education = selectedType().education;
    mark(Doubts.FOLDER, folderLabel, "Ordner", null);
    mark(Doubts.DATE, dateLabel, "Datum", dateField);
    mark(Doubts.SENDER, senderLabel, education ? "Autor" : "Absender", senderField);
    mark(Doubts.SUBJECT, subjectLabel, education ? "Titel oder Thema" : "Betreff", subjectField);
    List<String> open = new ArrayList<>(doubts.keySet());
    if (slotKey.equals("amount")) mark(Doubts.AMOUNT, slotLabel, "Betrag", slotField);
    else {
      open.remove(Doubts.AMOUNT);
      unmark(slotLabel, slotField);
    }
    doubtView.setText("⚠ Bitte prüfen: " + String.join(", ", open));
    doubtView.setVisibility(open.isEmpty() ? View.GONE : View.VISIBLE);
  }

  private void mark(String key, TextView label, String name, EditText field) {
    String why = doubts.get(key);
    if (why == null) {
      label.setText(name);
      unmark(label, field);
      return;
    }
    label.setText("⚠ " + name + " – " + why);
    label.setTextColor(Ui.warning(this));
    if (field != null) {
      field.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.warning(this)));
    }
  }

  private void unmark(TextView label, EditText field) {
    label.setTextColor(Ui.secondaryText(this));
    if (field != null) field.setBackgroundTintList(null);
  }

  /** Zum ersten markierten Feld springen. */
  private void showFirstDoubt() {
    for (String key : doubts.keySet()) {
      View v =
          key.equals(Doubts.FOLDER)
              ? folderLabel
              : key.equals(Doubts.DATE)
                  ? dateField
                  : key.equals(Doubts.SENDER) ? senderField : key.equals(Doubts.SUBJECT) ? subjectField : slotField;
      if (v == slotField) {
        if (!slotKey.equals("amount")) continue;
        showMore(true);
      }
      scroll.post(() -> scrollTo(v));
      return;
    }
  }

  /** Im Text gefundene Daten als Knoepfe ("Im Text: 10.12.2026 · 03.11.2026 …"). */
  private void showDateChips(List<LocalDate> dates) {
    if (dateChips == null) return;
    dateChips.removeAllViews();
    if (dates == null || dates.size() < 2) {
      dateChipsScroll.setVisibility(View.GONE);
      return;
    }
    TextView label = Ui.text(this, "Im Text:", 12);
    label.setTextColor(Ui.secondaryText(this));
    label.setPadding(0, 0, Ui.dp(this, 6), 0);
    dateChips.addView(label);
    java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy");
    for (LocalDate d : dates) {
      MaterialButton b = Ui.outlineButton(this, f.format(d), v -> dateField.setText(d.toString()));
      b.setMinWidth(0);
      b.setMinimumWidth(0);
      b.setTextSize(13);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.rightMargin = Ui.dp(this, 6);
      dateChips.addView(b, lp);
    }
    dateChipsScroll.setVisibility(View.VISIBLE);
  }

  /** Gelesene Artikel zum Antippen: Der angetippte kommt in den Betreff ("Kassenbon Spinnrolle"). */
  private void showItemChips(List<String> items) {
    if (itemChips == null) return;
    itemChips.removeAllViews();
    if (items == null || items.size() < 2) {
      itemChipsScroll.setVisibility(View.GONE);
      return;
    }
    TextView label = Ui.text(this, "Wofür:", 12);
    label.setTextColor(Ui.secondaryText(this));
    label.setPadding(0, 0, Ui.dp(this, 6), 0);
    itemChips.addView(label);
    for (String item : items) {
      MaterialButton b =
          Ui.outlineButton(
              this,
              item,
              v -> {
                String now = subjectField.getText().toString().trim();
                String first = now.split(" ")[0];
                boolean bill = first.matches("(?iu).*rechnung|kassenbon|quittung|beleg");
                subjectField.setText(bill ? first + " " + item : item);
              });
      b.setMinWidth(0);
      b.setMinimumWidth(0);
      b.setTextSize(13);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.rightMargin = Ui.dp(this, 6);
      itemChips.addView(b, lp);
    }
    itemChipsScroll.setVisibility(View.VISIBLE);
  }

  /** Alte Rechnung gescannt: Die ist meistens laengst bezahlt, also nachfragen statt erinnern. */
  private void askAlreadyPaid(Classifier.Result r) {
    if (editing != null || isFinishing() || !Classifier.T_INVOICE.equals(r.docType)) return;
    if (!r.dueDate.isBefore(LocalDate.now().minusDays(2))) return;
    String due = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").format(r.dueDate);
    new AlertDialog.Builder(this)
        .setTitle("Schon bezahlt?")
        .setMessage("Diese Rechnung war am " + due + " fällig.")
        .setPositiveButton(
            "Ja, bezahlt",
            (d, w) -> stateSpinner.setSelection(java.util.Arrays.asList(DocRecord.STATES).indexOf(DocRecord.STATE_PAID)))
        .setNegativeButton(
            "Noch offen",
            (d, w) -> stateSpinner.setSelection(java.util.Arrays.asList(DocRecord.STATES).indexOf(DocRecord.STATE_OPEN)))
        .show();
  }

  /**
   * Die App kennt diesen Typ, das Ablage-Profil noch nicht: in der Auswahl ergaenzen. Ins Profil
   * kommt er erst beim Speichern, und nur, wenn er dann noch gewaehlt ist.
   */
  private ArchiveConfig.Item addMissingType(String name) {
    if (!Classifier.T_PAY.equals(name) && !Classifier.T_OFFER.equals(name)) return null;
    if (ArchiveConfig.byName(config.types, name) != null) return null; // im Profil ausgeblendet
    ArchiveConfig.Item type = new ArchiveConfig.Item(ArchiveConfig.newId(), name, null);
    newType = type;
    typeItems.add(type);
    typeSpinner.setAdapter(Ui.spinnerAdapter(this, ArchiveConfig.names(typeItems)));
    return type;
  }

  /**
   * Erkanntes Datum von Hand durch ein deutlich spaeteres ersetzt (mehr als ein Jahr): Das erkannte
   * war vermutlich ein Geburtsdatum o. ae. und wird kuenftig nicht mehr als Dokumentdatum genommen.
   */
  private void learnWrongDate(LocalDate chosen) {
    if (detectedDate == null || chosen == null || chosen.equals(detectedDate)) return;
    if (detectedDate.isBefore(chosen.minusYears(1))) {
      settings.addIgnoredDate(detectedDate);
      AppLog.i(this, "Datum gelernt (kein Dokumentdatum): " + detectedDate);
    }
  }

  private void makeDatePicker(EditText field) {
    field.setFocusable(false);
    field.setOnClickListener(
        v -> {
          LocalDate d = parseDate(field.getText().toString());
          if (d == null) d = LocalDate.now();
          DatePickerDialog dlg =
              new DatePickerDialog(
                  this,
                  (view, y, m, day) -> field.setText(LocalDate.of(y, m + 1, day).toString()),
                  d.getYear(),
                  d.getMonthValue() - 1,
                  d.getDayOfMonth());
          if (field != dateField) {
            dlg.setButton(DatePickerDialog.BUTTON_NEUTRAL, "Leeren", (di, w) -> field.setText(""));
          }
          dlg.show();
        });
  }

  private void refreshThumbs() {
    if (thumbs == null) return;
    thumbs.removeAllViews();
    int h = Ui.dp(this, 110);
    for (int i = 0; i < pageFiles.size(); i++) {
      final int index = i;
      LinearLayout box = Ui.column(this, 4);
      ImageView iv = new ImageView(this);
      iv.setAdjustViewBounds(true);
      iv.setMaxHeight(h);
      Bitmap t = Pages.thumbnail(pageFiles.get(i), 300);
      if (t != null) iv.setImageBitmap(t);
      // Duenner Rand, sonst verschwindet weisses Papier auf weissem Grund
      iv.setBackgroundColor(0xFFBBBBBB);
      int edge = Math.max(1, Ui.dp(this, 1));
      iv.setPadding(edge, edge, edge, edge);
      box.addView(iv, new LinearLayout.LayoutParams(-2, h));
      TextView n = Ui.text(this, "Seite " + (i + 1), 12);
      box.addView(n);
      box.setOnClickListener(v -> pageMenu(index));
      thumbs.addView(box);
    }
  }

  private void pageMenu(int index) {
    if (saving || !analysisDone) return;
    String[] items = {"Nach links", "Nach rechts", "Drehen", "Neu aufnehmen", "Seite löschen"};
    new AlertDialog.Builder(this)
        .setTitle("Seite " + (index + 1))
        .setItems(
            items,
            (d, which) -> {
              switch (which) {
                case 0:
                  movePage(index, index - 1);
                  break;
                case 1:
                  movePage(index, index + 1);
                  break;
                case 2:
                  rotatePage(index);
                  break;
                case 3:
                  retakeIndex = index;
                  retakeLauncher.launch(
                      new android.content.Intent(this, ScanActivity.class)
                          .putExtra(ScanActivity.EXTRA_SINGLE, true));
                  break;
                default:
                  deletePage(index);
                  break;
              }
            })
        .show();
  }

  private int retakeIndex = -1;

  /** Seite neu aufnehmen: neue Aufnahme ersetzt die alte Seite, Text wird neu erkannt. */
  private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> retakeLauncher =
      registerForActivityResult(
          new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
          this::onRetakeResult);

  private void onRetakeResult(androidx.activity.result.ActivityResult res) {
    if (res.getResultCode() != RESULT_OK || res.getData() == null || retakeIndex < 0) return;
    String path = res.getData().getStringExtra(ScanActivity.RESULT_PAGE);
    if (path == null || retakeIndex >= pageFiles.size()) return;
    final int index = retakeIndex;
    File newFile = new File(path);
    File target = pageFiles.get(index);
    analysisDone = false;
    Ui.enable(saveButton, false);
    status.setText("Seite " + (index + 1) + " wird neu erkannt…");
    worker.execute(
        () -> {
          try {
            // Name passend zum Filter der neuen Aufnahme (Schwarzweiss = "_sw")
            String base = target.getName().replace("_sw.jpg", ".jpg").replace(".jpg", "");
            File dest = new File(target.getParentFile(), base + (PdfBuilder.isBlackWhite(newFile) ? "_sw.jpg" : ".jpg"));
            Files.copy(newFile.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (!dest.equals(target)) {
              target.delete();
              pageFiles.set(index, dest);
            }
            ScanActivity.deleteDir(newFile.getParentFile().getParentFile());
            blankPages.clear();
            analyzePage(index);
          } catch (Exception e) {
            AppLog.e(this, "Seite neu aufnehmen fehlgeschlagen", e);
          }
          ui(
              () -> {
                rebuildFullText();
                applySuggestions(true);
                refreshThumbs();
                analysisDone = true;
                Ui.enable(saveButton, true);
                status.setText(pageFiles.size() + " Seite(n) · Seite " + (index + 1) + " ersetzt");
              });
        });
  }

  private void movePage(int from, int to) {
    if (to < 0 || to >= pageFiles.size()) return;
    pageFiles.add(to, pageFiles.remove(from));
    texts.add(to, texts.remove(from));
    rebuildFullText();
    refreshThumbs();
  }

  private void deletePage(int index) {
    if (pageFiles.size() <= 1) {
      Ui.toast(this, "Die letzte Seite kann nicht gelöscht werden. Stattdessen verwerfen.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Seite löschen?")
        .setPositiveButton(
            "Löschen",
            (d, w) -> {
              pageFiles.remove(index).delete();
              texts.remove(index);
              rebuildFullText();
              refreshThumbs();
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void rotatePage(int index) {
    analysisDone = false;
    Ui.enable(saveButton, false);
    status.setText("Seite wird gedreht…");
    File f = pageFiles.get(index);
    worker.execute(
        () -> {
          try {
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
            b = Pages.rotate(b, 90);
            Pages.saveJpeg(b, f, Settings.QUALITY_JPEG[settings.quality()]);
            Ocr.PageText pt = settings.ocrEnabled() ? Ocr.recognize(this, b) : null;
            b.recycle();
            runOnUiThread(
                () -> {
                  texts.set(index, pt);
                  rebuildFullText();
                  applySuggestions(true);
                  refreshThumbs();
                  analysisDone = true;
                  Ui.enable(saveButton, true);
                  status.setText(pageFiles.size() + " Seite(n)");
                });
          } catch (Exception e) {
            AppLog.e(this, "Seite konnte nicht gedreht werden", e);
            runOnUiThread(
                () -> {
                  analysisDone = true;
                  Ui.enable(saveButton, true);
                  status.setText("Drehen fehlgeschlagen");
                });
          }
        });
  }

  // ------------------------------------------------------------------ Erkennung

  private void startAnalysis() {
    worker.execute(
        () -> {
          String text = "";
          try {
            if (importedPdf != null) {
              ui(() -> status.setText("Text wird aus dem PDF gelesen…"));
              text = PdfBuilder.extractText(importedPdf, 5);
            } else if (settings.ocrEnabled()) {
              for (int i = 0; i < pageFiles.size(); i++) {
                final int n = i + 1;
                ui(() -> status.setText("Lokale Erkennung… Seite " + n + " von " + pageFiles.size()));
                analyzePage(i);
              }
            }
          } catch (Exception e) {
            AppLog.e(this, "Texterkennung fehlgeschlagen", e);
          }
          final String pdfText = text;
          final int count = importedPdf != null ? PdfBuilder.pageCount(importedPdf) : pageFiles.size();
          ui(
              () -> {
                if (importedPdf != null) fullText = pdfText;
                else rebuildFullText();
                applySuggestions(false);
                analysisDone = true;
                Ui.enable(saveButton, true);
                status.setText(
                    count
                        + " Seite(n)"
                        + (importedPdf != null ? " · Original-PDF · unverändert" : "")
                        + (fullText.trim().isEmpty() ? "" : " · Text erkannt")
                        + (rotatedPages.isEmpty() ? "" : " · Seite " + joinPages(rotatedPages) + " automatisch gedreht"));
                refreshThumbs();
                askRemoveBlankPages();
              });
        });
  }

  /** Die (einzige) Seite ist ein schmaler Streifen. */
  private boolean slip;

  private final List<Integer> rotatedPages = new ArrayList<>();
  private final List<Integer> blankPages = new ArrayList<>();

  /**
   * Eine Seite erkennen. Dabei: leere Seite erkennen, und falls kaum Text gefunden wird, die
   * Seite probehalber gedreht lesen (90/180/270 Grad) und die beste Ausrichtung uebernehmen.
   */
  private void analyzePage(int i) throws Exception {
    File f = pageFiles.get(i);
    Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
    if (b == null) return;
    // Schmaler, langer Streifen: fast sicher ein Kassenbon
    if (i == 0) slip = pageFiles.size() == 1 && Math.max(b.getWidth(), b.getHeight()) > 2.1 * Math.min(b.getWidth(), b.getHeight());
    Ocr.PageText pt = Ocr.recognize(this, b);
    boolean blank = Pages.inkRatio(b) < 0.003 && pt.words.size() < 3;
    if (blank) {
      blankPages.add(i);
    } else if (pt.meanConf < 60 || pt.words.size() < 10) {
      int best = 0;
      Bitmap small = Pages.scaledCopy(b, 1200);
      int upright = Ocr.quickLetters(this, small);
      int most = upright;
      for (int deg : new int[] {180, 90, 270}) {
        Bitmap r = Pages.rotatedCopy(small, deg);
        int c = Ocr.quickLetters(this, r);
        r.recycle();
        if (c > most) {
          best = deg;
          most = c;
        }
      }
      small.recycle();
      // Nur drehen, wenn in der anderen Richtung deutlich mehr echte Woerter herauskommen
      if (best != 0 && most >= 40 && most > upright * 2) {
        b = Pages.rotate(b, best);
        Pages.saveJpeg(b, f, Settings.QUALITY_JPEG[settings.quality()]);
        pt = Ocr.recognize(this, b);
        rotatedPages.add(i);
        AppLog.i(this, "Seite " + (i + 1) + " automatisch um " + best + "° gedreht");
      }
    }
    b.recycle();
    texts.set(i, pt);
  }

  private static String joinPages(List<Integer> pages) {
    StringBuilder sb = new StringBuilder();
    for (int p : pages) sb.append(sb.length() > 0 ? ", " : "").append(p + 1);
    return sb.toString();
  }

  /** Leere Seiten (z. B. Rueckseiten) nach der Erkennung zum Entfernen anbieten. */
  private void askRemoveBlankPages() {
    if (blankPages.isEmpty() || blankPages.size() >= pageFiles.size()) return;
    String which = joinPages(blankPages);
    new AlertDialog.Builder(this)
        .setTitle(blankPages.size() == 1 ? "Leere Seite?" : "Leere Seiten?")
        .setMessage("Seite " + which + " scheint leer zu sein (z. B. eine Rückseite). Entfernen?")
        .setPositiveButton(
            "Entfernen",
            (d, w) -> {
              for (int k = blankPages.size() - 1; k >= 0; k--) {
                int idx = blankPages.get(k);
                pageFiles.remove(idx).delete();
                texts.remove(idx);
              }
              blankPages.clear();
              rebuildFullText();
              refreshThumbs();
              status.setText(pageFiles.size() + " Seite(n) · leere Seiten entfernt");
            })
        .setNegativeButton(
            "Behalten",
            (d, w) -> blankPages.clear())
        .show();
  }

  private void ui(Runnable r) {
    runOnUiThread(r);
  }

  private void rebuildFullText() {
    StringBuilder sb = new StringBuilder();
    for (Ocr.PageText pt : texts) {
      if (pt != null) sb.append(pt.fullText).append('\n');
    }
    fullText = sb.toString();
  }

  /** Kurzname zu einem gelesenen Absender: aus dem Profil, aus Gelerntem oder ohne Rechtsform. */
  private String shortSender(String name) {
    String shortName = SenderNames.shortName(config, name);
    if (name.isEmpty() || !shortName.equals(name)) return shortName;
    // Noch kein Kurzname, aber schon abgelegt: "Musterbank GmbH & Co KG" -> "Musterbank"
    SenderRules.Rule known = settings.rules().find(name);
    return known != null && !known.name.isEmpty() ? known.name : Rulebook.shortName(name);
  }

  private boolean knownSender(String name) {
    return !name.isEmpty()
        && (SenderNames.find(config, name) != null
            || settings.rules().find(name) != null
            || Rulebook.known(name) != null);
  }

  /** Vorschlaege eintragen. onlyEmpty = nur leere Felder fuellen (nach Drehen). */
  private void applySuggestions(boolean onlyEmpty) {
    filling = true;
    try {
      fillSuggestions(onlyEmpty);
    } finally {
      filling = false;
    }
    showDoubts();
  }

  private void fillSuggestions(boolean onlyEmpty) {
    Classifier.Result r =
        Classifier.analyze(
            fullText, LocalDate.now(), config.profileNames(), settings.ignoredDates(), config, settings.rules().offKinds(), slip);
    if (!onlyEmpty) {
      if (r.profileIndex == 2) {
        ArchiveConfig.Item hh = ArchiveConfig.byName(profileItems, ArchiveConfig.HOUSEHOLD);
        if (hh != null) profileSpinner.setSelection(profileItems.indexOf(hh));
      } else if (r.profileIndex >= 0 && r.profileIndex < profileItems.size()) {
        profileSpinner.setSelection(r.profileIndex);
      }
      ArchiveConfig.Item type = ArchiveConfig.byName(typeItems, r.docType);
      if (type == null) type = addMissingType(r.docType);
      // Typ gibt es im Ablage-Profil nicht: Allgemeines Dokument, nie "Rechnung"
      if (type == null) type = ArchiveConfig.byName(typeItems, Classifier.T_GENERAL);
      if (type != null) typeSpinner.setSelection(typeItems.indexOf(type));
      recognized = r;
    }
    // Absender: Kurzname, wenn bekannt ("Musterfirma Technik GmbH" -> "Musterfirma")
    detectedSender = r.sender == null ? "" : r.sender.trim();
    String shortSender = shortSender(detectedSender);
    String subject = r.subject;
    if (subject.isEmpty() || r.subjectWeak) {
      // Kein Betreff im Text: der Name der importierten Datei sagt oft, worum es geht
      String fromFile =
          importedPdf == null ? "" : Classifier.titleFromFileName(importedPdf.getName(), shortSender);
      if (!fromFile.isEmpty()) subject = fromFile;
    }
    boolean subjectFound = !subject.equals(r.subject);
    if (r.date != null && (!onlyEmpty || dateField.getText().toString().equals(LocalDate.now().toString()))) {
      dateField.setText(r.date.toString());
    }
    if (editing == null) detectedDate = r.date;
    showDateChips(r.dates);
    showItemChips(r.items);
    setIfEmpty(senderField, shortSender, onlyEmpty);
    setIfEmpty(subjectField, subject, onlyEmpty);
    suggestedSubject = subjectField.getText().toString().trim();
    String before = suggestedSubject;
    if (!onlyEmpty) {
      applyFiling(r.sender);
      applyKeep();
    }
    if (editing == null) {
      subjectFound |= !suggestedSubject.equals(before); // gelernt
      Map<String, String> found =
          Doubts.find(
              r,
              senderField.getText().toString(),
              knownSender(detectedSender) || knownSender(shortSender),
              subjectField.getText().toString(),
              subjectFound,
              keepPlace || folderFound);
      // Seite neu aufgenommen: Was schon geprueft ist, nicht wieder markieren
      if (onlyEmpty) found.keySet().retainAll(doubts.keySet());
      doubts.clear();
      doubts.putAll(found);
    }
    if (!r.amount.isEmpty() && (!onlyEmpty || slotValues.getOrDefault("amount", "").isEmpty())) {
      slotValues.put("amount", r.amount);
    }
    if (!r.reference.isEmpty() && (!onlyEmpty || slotValues.getOrDefault("reference", "").isEmpty())) {
      slotValues.put("reference", r.reference);
    }
    suggestExtra("Rechnungsnummer", r.invoiceNumber, onlyEmpty);
    suggestExtra("Kundennummer", r.customerNumber, onlyEmpty);
    suggestExtra("Fälligkeit", r.dueDate != null ? r.dueDate.toString() : "", onlyEmpty);
    if (r.dueDate != null && dueField.getText().toString().isEmpty()) {
      dueField.setText(r.dueDate.toString());
      // Lastschrift: nichts zu ueberweisen, Frist nur zur Info
      if (r.directDebit) stateSpinner.setSelection(0);
      else if (!onlyEmpty) askAlreadyPaid(r);
    }
    updateFormForType();

    StringBuilder h = new StringBuilder();
    if (importedPdf == null && !settings.ocrEnabled()) {
      h.append("Texterkennung ist in den Einstellungen deaktiviert.\n");
    } else if (fullText.trim().isEmpty()) {
      h.append("Kein Text erkannt. Datum und Namen prüfen.\n");
    } else if (readBadly()) {
      h.append("Schlecht lesbar. Bitte alle Angaben prüfen oder die Seite neu aufnehmen.\n");
    }
    hints.setText(h.toString().trim());
    hints.setVisibility(h.length() > 0 ? View.VISIBLE : View.GONE);
    updateFileName();
  }

  /** Die Texterkennung war sich bei den meisten Woertern unsicher. */
  private boolean readBadly() {
    double sum = 0;
    int words = 0;
    for (Ocr.PageText pt : texts) {
      if (pt == null) continue;
      sum += pt.meanConf * pt.words.size();
      words += pt.words.size();
    }
    return words > 0 && sum / words < 55;
  }

  /** Fuer den Ordner gab es beim letzten Vorschlag einen Treffer. */
  private boolean folderFound;

  /**
   * Ablage vorschlagen: zuerst die Regeln des Ablage-Profils (oberste passende gewinnt), sonst die
   * gelernte Zuordnung fuer diesen Absender, sonst bleibt der Vorschlag aus dem Inhalt.
   */
  private void applyFiling(String sender) {
    if (editing != null) return;
    boolean outer = filling;
    filling = true;
    String shown = senderField.getText().toString().trim();
    String s = sender == null || sender.trim().isEmpty() ? shown : sender.trim();
    Filing.Decision d =
        Filing.decide(
            config,
            settings.rules(),
            categoryItems,
            recognized,
            s,
            shown.isEmpty() ? s : shown,
            subjectField.getText().toString(),
            fullText,
            selectedType().name);
    matchedRule = d.rule;
    int ci = d.folder == null ? -1 : categoryItems.indexOf(d.folder);
    int ti = ArchiveConfig.indexOf(typeItems, d.typeId);
    int pi = ArchiveConfig.indexOf(profileItems, d.profileId);
    if (ti >= 0) typeSpinner.setSelection(ti);
    if (pi >= 0) profileSpinner.setSelection(pi);
    if (ci >= 0) setCategory(ci);
    folderFound = ci >= 0 && !d.reason.isEmpty();
    if (folderFound) doubts.remove(Doubts.FOLDER);
    suggestionReason = d.reason;
    // Gelernter Betreff ("Strom {jahr}"), solange der Nutzer nichts anderes getippt hat
    if (recognized != null && !d.subjectTemplate.isEmpty()) {
      String now = subjectField.getText().toString().trim();
      String learned = Rulebook.fill(d.subjectTemplate, recognized.period);
      if (!learned.isEmpty() && (now.isEmpty() || now.equals(suggestedSubject))) {
        subjectField.setText(learned);
        suggestedSubject = learned;
        doubts.remove(Doubts.SUBJECT);
      }
    }
    filling = outer;
    updateSuggestion();
    if (!filling) showDoubts();
  }

  /** Ordner im Ablage-Profil, dessen Pfad zum bisherigen Drive-Ordner passt (laengster Treffer). */
  private int matchSourceCategory() {
    if (sourceFolderPath.isEmpty()) return -1;
    List<String> seg = new ArrayList<>();
    for (String p : sourceFolderPath.split(" / ")) seg.add(FilingRules.fold(p));
    int best = -1;
    int bestLen = 0;
    for (int offset = 0; offset <= 1 && offset < seg.size(); offset++) {
      for (int i = 0; i < categoryItems.size(); i++) {
        List<ArchiveConfig.Item> chain = config.chain(categoryItems.get(i));
        if (chain.isEmpty() || chain.size() + offset > seg.size() || chain.size() <= bestLen) continue;
        boolean ok = true;
        for (int k = 0; k < chain.size() && ok; k++) {
          ok = FilingRules.fold(chain.get(k).name).equals(seg.get(offset + k));
        }
        if (ok) {
          best = i;
          bestLen = chain.size();
        }
      }
    }
    return best;
  }

  /**
   * Nach dem Vorschlag aus Regeln/Gelerntem: merken, was vorgeschlagen wurde, und (Schalter an)
   * den bisherigen Ort wiederherstellen. Weicht der Vorschlag ab, zeigt der Hinweis ihn an.
   */
  private void applyKeep() {
    if (sourceFolderId.isEmpty() || editing != null) return;
    if (keepIndex < 0) keepIndex = matchSourceCategory();
    suggestedIndex = categoryIndex;
    suggestedReason = suggestionReason;
    if (keepPlace && keepIndex >= 0) setCategory(keepIndex);
    updateKeepHint();
    updateSuggestion();
  }

  private void setKeepPlace(boolean on) {
    if (keepUpdating) return;
    keepPlace = on;
    if (on) {
      if (keepIndex >= 0) setCategory(keepIndex);
    } else if (suggestedIndex >= 0) {
      setCategory(suggestedIndex);
      suggestionReason = suggestedReason;
    }
    updateKeepHint();
    updateSuggestion();
  }

  /** "Nach deinen Regeln kaeme es nach …" – nur bei Regel oder gelernter Zuordnung. */
  private void updateKeepHint() {
    if (keepHint == null) return;
    boolean byRule =
        suggestedReason.startsWith("Regel")
            || suggestedReason.startsWith("wie bisher")
            || suggestedReason.startsWith("Standardregelwerk (");
    boolean differs = suggestedIndex >= 0 && suggestedIndex != keepIndex;
    if (keepPlace && byRule && differs) {
      keepHint.setText(
          "Hinweis: Nach deinen Regeln käme es nach "
              + config.displayPath(categoryItems.get(suggestedIndex))
              + " ("
              + suggestedReason
              + ").");
      keepHint.setVisibility(View.VISIBLE);
      keepMoveButton.setVisibility(View.VISIBLE);
    } else {
      keepHint.setVisibility(View.GONE);
      keepMoveButton.setVisibility(View.GONE);
    }
  }

  /** Ordner setzen und alles Abhaengige aktualisieren. */
  private void setCategory(int index) {
    if (categoryItems.isEmpty()) return;
    categoryIndex = Math.max(0, Math.min(index, categoryItems.size() - 1));
    updateFormForType();
    updateFileName();
  }

  /** Ordner aus dem Baum waehlen, mit Suche. */
  private void pickCategory() {
    LinearLayout box = Ui.column(this, 16);
    EditText search = Ui.edit(this, "", "Suchen, z. B. Lohn");
    search.setSingleLine(true);
    box.addView(search);
    android.widget.ListView lv = new android.widget.ListView(this);
    box.addView(lv, new LinearLayout.LayoutParams(-1, Ui.dp(this, 420)));
    List<Integer> shown = new ArrayList<>();
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
    lv.setAdapter(adapter);
    Map<String, Integer> depth = new HashMap<>();
    for (ArchiveConfig.Node n : config.tree()) depth.put(n.item.id, n.depth);
    Runnable filter =
        () -> {
          String q = FilingRules.fold(search.getText().toString());
          adapter.clear();
          shown.clear();
          for (int i = 0; i < categoryItems.size(); i++) {
            ArchiveConfig.Item it = categoryItems.get(i);
            String path = config.displayPath(it);
            if (!q.isEmpty() && !FilingRules.fold(path).contains(q)) continue;
            String label;
            if (q.isEmpty()) {
              int d = depth.getOrDefault(it.id, 0);
              StringBuilder sb = new StringBuilder();
              for (int k = 0; k < d; k++) sb.append("      ");
              label = sb + (d > 0 ? "└ " : "") + it.name;
            } else {
              label = path;
            }
            if (i == categoryIndex) label = "● " + label;
            adapter.add(label);
            shown.add(i);
          }
          adapter.notifyDataSetChanged();
        };
    filter.run();
    search.addTextChangedListener(Ui.onChange(filter));
    AlertDialog dlg =
        new AlertDialog.Builder(this)
            .setTitle("Ordner wählen")
            .setView(box)
            .setNegativeButton("Abbrechen", null)
            .create();
    lv.setOnItemClickListener(
        (p, v, pos, id) -> {
          setCategory(shown.get(pos));
          if (matchedRule == null || !matchedRule.categoryId.equals(selectedCategory().id)) {
            suggestionReason = "von Hand gewählt";
          }
          if (keepPlace && categoryIndex != keepIndex && keepSwitch != null) {
            keepUpdating = true;
            keepSwitch.setChecked(false);
            keepPlace = false;
            keepUpdating = false;
            updateKeepHint();
          }
          checked(Doubts.FOLDER);
          updateSuggestion();
          dlg.dismiss();
        });
    dlg.show();
  }

  /** Karte "Ordner": wohin genau (mit Jahres- und Personenordner) und warum. */
  private void updateSuggestion() {
    if (folderPath == null || categoryItems.isEmpty()) return;
    if (keepPlace) {
      folderPath.setText(
          "📁 " + (sourceFolderPath.isEmpty() ? "(Zielordner)" : sourceFolderPath.replace(" / ", " › ")));
      folderReason.setText(
          keepIndex < 0
              ? "Bleibt am bisherigen Ort in Drive. Der Ordner steht nicht im Ablage-Profil."
              : "Bleibt am bisherigen Ort in Drive");
      return;
    }
    ArchiveConfig.Item cat = selectedCategory();
    ArchiveConfig.Item prof = profileItems.get(Math.max(0, profileSpinner.getSelectedItemPosition()));
    DocRecord tmp = new DocRecord();
    LocalDate d = parseDate(dateField.getText().toString());
    tmp.date = d != null ? d.toString() : "";
    tmp.subject = subjectField.getText().toString();
    List<String> parts = new ArrayList<>();
    if (settings.profileFolders()) parts.add(prof.name);
    for (ArchiveConfig.Item c : config.chain(cat)) parts.add(c.name);
    String course = slotKey.equals("course") ? ArchiveConfig.clean(slotField.getText().toString()) : "";
    if (cat.course && !course.isEmpty()) parts.add(course);
    parts.addAll(DriveArchive.autoSubfolders(settings, config, cat, prof, tmp));
    folderPath.setText("📁 " + String.join(" › ", parts));
    folderReason.setText(
        (suggestionReason.isEmpty() ? "Keine Regel – bitte prüfen" : suggestionReason) + " · antippen zum Ändern");
  }

  private void suggestExtra(String key, String value, boolean onlyEmpty) {
    if (value == null || value.isEmpty()) return;
    EditText field = extraFields.get(key);
    String current = field != null ? field.getText().toString() : extraValues.getOrDefault(key, "");
    if (onlyEmpty && !current.isEmpty()) return;
    extraValues.put(key, value);
    if (field != null) field.setText(value);
  }

  private ArchiveConfig.Item selectedType() {
    return typeItems.get(Math.max(0, typeSpinner.getSelectedItemPosition()));
  }

  private ArchiveConfig.Item selectedCategory() {
    return categoryItems.get(Math.max(0, Math.min(categoryIndex, categoryItems.size() - 1)));
  }

  /** Beschriftungen, Feld Betrag/Kurs/Referenz und Zusatzfelder passend zu Typ und Kategorie. */
  private void updateFormForType() {
    if (slotField == null) return;
    ArchiveConfig.Item type = selectedType();
    ArchiveConfig.Item cat = selectedCategory();
    String key;
    if (type.name.equals("Rechnung") || type.name.equals("Kassenbon")) {
      key = "amount";
      slotLabel.setText("Betrag");
      slotField.setHint("z. B. 49,90 €");
      slotHelp.setText("Endbetrag der Rechnung. Das Archiv zeigt die Summe der gefilterten Dokumente.");
    } else if (cat.course) {
      key = "course";
      slotLabel.setText("Kurs · optionaler Unterordner");
      slotField.setHint("z. B. Mathematik 1");
      slotHelp.setText("Name des Kurses. Die App legt dafür einen Unterordner an.");
    } else {
      key = "reference";
      slotLabel.setText("Referenz");
      slotField.setHint("z. B. Vertragsnummer KV-4711");
      slotHelp.setText(
          "Eine Nummer, unter der der Absender dich führt: Vertrags-, Kunden-, Versicherungs- oder"
              + " Aktenzeichen. Nicht im Dateinamen, aber im Archiv suchbar.");
    }
    slotKey = key;
    boolean outer = filling;
    filling = true;
    slotField.setText(slotValues.getOrDefault(key, ""));
    filling = outer;
    // Der Kurs bestimmt den Unterordner, steht also beim Ordner; sonst unter "Mehr Angaben"
    LinearLayout home = key.equals("course") ? courseBox : more;
    if (slotBox.getParent() != home) {
      ((LinearLayout) slotBox.getParent()).removeView(slotBox);
      home.addView(slotBox, key.equals("course") ? 0 : more.indexOfChild(typeSpinner) + 1);
    }

    // Zusatzfelder neu aufbauen, Eingaben bleiben im Speicher
    for (Map.Entry<String, EditText> e : extraFields.entrySet()) {
      extraValues.put(e.getKey(), e.getValue().getText().toString());
    }
    extraFields.clear();
    advanced.removeAllViews();
    for (String name : type.extra) {
      // Zusatzfeld "Referenz" doppelt sich mit dem Feld oben: Wert dorthin uebernehmen
      if (key.equals("reference") && name.trim().equalsIgnoreCase("Referenz")) {
        String old = extraValues.getOrDefault(name, "");
        if (!old.isEmpty() && slotField.getText().toString().trim().isEmpty()) {
          slotField.setText(old);
        }
        extraValues.remove(name);
        continue;
      }
      advanced.addView(Ui.label(this, name));
      String explain = extraHelp(name);
      if (!explain.isEmpty()) advanced.addView(help(explain));
      EditText f = Ui.edit(this, extraValues.getOrDefault(name, ""), "");
      if (name.toLowerCase(java.util.Locale.GERMAN).contains("fällig")
          || name.toLowerCase(java.util.Locale.GERMAN).contains("datum")) {
        f.setHint("JJJJ-MM-TT");
        makeDatePicker(f);
      }
      advanced.addView(f);
      extraFields.put(name, f);
    }
    updateMoreLabel();
    showDoubts();
  }

  /** Graue Erklaerung unter einem Feld. */
  private TextView help(String text) {
    TextView t = Ui.text(this, text, 12);
    t.setTextColor(Ui.secondaryText(this));
    t.setPadding(0, 0, 0, Ui.dp(this, 4));
    return t;
  }

  /** Erklaerung fuer bekannte Zusatzfelder (leer = keine). */
  private static String extraHelp(String name) {
    String n = name.trim().toLowerCase(java.util.Locale.GERMAN);
    if (n.equals("anmerkung") || n.equals("notiz") || n.equals("bemerkung")) {
      return "Freier Text nur für dich, z. B. „Widerspruch eingelegt am 3.1.“ oder „über Arbeitgeber"
          + " bezahlt“. Nicht im Dateinamen, aber im Archiv suchbar.";
    }
    if (n.equals("rechnungsnummer")) return "Nummer der Rechnung, steht meist oben rechts.";
    if (n.equals("kundennummer")) return "Deine Nummer beim Absender.";
    if (n.contains("fällig")) return "Bis wann bezahlt werden muss.";
    if (n.equals("semester")) return "z. B. WS 2026/27";
    if (n.equals("dozent")) return "Name der Lehrkraft";
    if (n.equals("modul")) return "Name oder Nummer des Moduls";
    return "";
  }

  private static void setIfEmpty(EditText f, String value, boolean onlyEmpty) {
    if (value == null || value.isEmpty()) return;
    if (onlyEmpty && !f.getText().toString().trim().isEmpty()) return;
    f.setText(value);
  }

  private void showRecognizedText() {
    List<String> lines = Classifier.cleanLines(fullText);
    if (lines.isEmpty()) {
      Ui.toast(this, "Kein Text erkannt.");
      return;
    }
    String[] arr = lines.toArray(new String[0]);
    new AlertDialog.Builder(this)
        .setTitle("Zeile antippen, um sie zu übernehmen")
        .setItems(arr, (d, which) -> useLine(arr[which]))
        .setNegativeButton("Schließen", null)
        .show();
  }

  private void useLine(String line) {
    List<String> labels = new ArrayList<>();
    List<Runnable> actions = new ArrayList<>();
    boolean education = selectedType().education;
    labels.add(education ? "Als Titel oder Thema" : "Als Betreff");
    actions.add(() -> subjectField.setText(Classifier.tidySubject(line)));
    labels.add(education ? "Als Autor" : "Als Absender");
    actions.add(() -> senderField.setText(Classifier.tidySender(line)));
    labels.add(
        "Als " + (slotKey.equals("amount") ? "Betrag" : slotKey.equals("course") ? "Kurs" : "Referenz"));
    actions.add(() -> slotField.setText(line));
    for (Map.Entry<String, EditText> e : extraFields.entrySet()) {
      labels.add("Als " + e.getKey());
      actions.add(
          () -> {
            e.getValue().setText(line);
            showMore(true);
          });
    }
    new AlertDialog.Builder(this)
        .setTitle(line)
        .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
        .show();
  }

  private void pickRememberedSubject() {
    List<String> list = settings.rememberedSubjects();
    if (list.isEmpty()) {
      Ui.toast(this, "Noch keine Betreffs gemerkt.");
      return;
    }
    String[] arr = list.toArray(new String[0]);
    new AlertDialog.Builder(this)
        .setTitle("Gemerkte Betreffs")
        .setItems(arr, (d, w) -> subjectField.setText(arr[w]))
        .show();
  }

  private void updateFileName() {
    if (fileNameField == null) return;
    if (!manualName) {
      settingNameAuto = true;
      fileNameField.setText(autoFileName(parseDate(dateField.getText().toString())));
      settingNameAuto = false;
    }
    updateSuggestion();
  }

  /** Dateiname nach dem Namensschema des gewaehlten Ordners. */
  private String autoFileName(LocalDate date) {
    if (categoryItems.isEmpty() || typeSpinner == null) {
      return Classifier.fileName(date, senderField.getText().toString(), subjectField.getText().toString());
    }
    return NameScheme.render(
        config.effectiveScheme(selectedCategory()),
        date,
        selectedType().name,
        senderField.getText().toString(),
        subjectField.getText().toString());
  }

  private static LocalDate parseDate(String s) {
    try {
      return LocalDate.parse(s.trim());
    } catch (Exception e) {
      return null;
    }
  }

  private void fillFromRecord(DocRecord d) {
    selectItem(profileSpinner, profileItems, d.profileId, d.profile);
    ArchiveConfig.Item cat = ArchiveConfig.byId(categoryItems, d.categoryId);
    if (cat == null) cat = ArchiveConfig.byName(categoryItems, d.category);
    if (cat != null) setCategory(categoryItems.indexOf(cat));
    suggestionReason = "bisherige Ablage";
    selectItem(typeSpinner, typeItems, d.typeId, d.docType);
    dateField.setText(d.date);
    senderField.setText(d.sender);
    subjectField.setText(d.subject);
    slotValues.put("amount", d.amount);
    slotValues.put("course", d.course);
    slotValues.put("reference", d.reference);
    extraValues.putAll(d.extras);
    dueField.setText(d.due);
    stateSpinner.setSelection(Math.max(0, java.util.Arrays.asList(DocRecord.STATES).indexOf(d.state)));
    taxSwitch.setChecked(d.tax);
    updateFormForType();
    setManualName(d.manualName);
    if (manualName) {
      settingNameAuto = true;
      fileNameField.setText(d.fileName);
      settingNameAuto = false;
    } else {
      updateFileName();
    }
  }

  private static void selectItem(
      Spinner sp, List<ArchiveConfig.Item> list, String id, String name) {
    ArchiveConfig.Item it = ArchiveConfig.byId(list, id);
    if (it == null) it = ArchiveConfig.byName(list, name);
    if (it != null) sp.setSelection(list.indexOf(it));
  }

  // ------------------------------------------------------------------ Speichern

  private void save() {
    if (saving || !analysisDone) return;
    LocalDate date = parseDate(dateField.getText().toString());
    if (date == null) {
      Ui.toast(this, "Bitte ein gültiges Datum wählen.");
      return;
    }
    if (editing == null) {
      learnWrongDate(date);
    }
    if (editing == null) {
      // Schon abgelegt? (zweimal gescannt, per Post und per E-Mail ...)
      DuplicateCheck.Doc me = new DuplicateCheck.Doc();
      me.date = date.toString();
      me.sender = senderField.getText().toString().trim();
      me.subject = subjectField.getText().toString().trim();
      me.amount = slotKey.equals("amount") ? slotField.getText().toString().trim() : "";
      EditText inv = extraFields.get("Rechnungsnummer");
      me.invoiceNo = inv != null ? inv.getText().toString().trim() : extraValues.getOrDefault("Rechnungsnummer", "");
      List<DuplicateCheck.Doc> all = new java.util.ArrayList<>();
      for (DocRecord d : Store.all(this)) all.add(DuplicateCheck.Doc.of(d));
      for (ArchiveIndex.Entry e : ArchiveActivity.cachedEntries(this)) all.add(DuplicateCheck.Doc.of(e));
      List<DuplicateCheck.Doc> dup = DuplicateCheck.find(me, all);
      if (!dup.isEmpty()) {
        StringBuilder sb = new StringBuilder("Ein Dokument mit denselben Angaben gibt es schon:\n");
        for (int i = 0; i < Math.min(3, dup.size()); i++) {
          sb.append("\n• ").append(dup.get(i).title).append(" – ").append(dup.get(i).where);
        }
        if (dup.size() > 3) sb.append("\n• … und ").append(dup.size() - 3).append(" weitere");
        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Schon abgelegt?")
            .setMessage(sb.toString())
            .setPositiveButton("Trotzdem speichern", (d, w) -> askRuleThenSave(date))
            .setNeutralButton("Verwerfen", (d, w) -> confirmDiscard())
            .setNegativeButton("Zurück", null)
            .show();
        return;
      }
    }
    askRuleThenSave(date);
  }

  /**
   * "Immer so machen?": Gab es keine Regel, wird angeboten, aus dieser Ablage eine Regel zu machen.
   * Hat eine Regel gegriffen und der Ordner wurde geaendert, wird angeboten, sie anzupassen.
   */
  private void askRuleThenSave(LocalDate date) {
    String sender = senderField.getText().toString().trim();
    ArchiveConfig.Item cat = selectedCategory();
    ArchiveConfig.Item type = selectedType();
    if (editing != null || sender.isEmpty() || !settings.askRules() || keepPlace) {
      doSave(date);
      return;
    }
    if (matchedRule != null) {
      if (matchedRule.categoryId.equals(cat.id)) {
        doSave(date);
        return;
      }
      ArchiveConfig.Item old = config.category(matchedRule.categoryId);
      Rulebook.Kind kind = recognized == null ? null : recognized.kind;
      AlertDialog.Builder ask = new AlertDialog.Builder(this);
      if (kind != null && FilingRules.onlySender(matchedRule)) {
        // Die Regel schaut nur auf den Absender: fuer andere Dokumentarten soll sie weiter gelten
        ask.setNeutralButton("Nur „" + kind.name + "“", (d, w) -> doSave(date));
      }
      ask
          .setTitle("Regel anpassen?")
          .setMessage(
              "Die Regel „" + (matchedRule.name.isEmpty() ? FilingRules.suggestName(matchedRule) : matchedRule.name)
                  + "“ legt nach\n" + config.displayPath(old)
                  + "\n\nKünftig stattdessen nach\n" + config.displayPath(cat) + "?")
          .setPositiveButton(
              "Anpassen",
              (d, w) -> {
                ArchiveConfig cfg = settings.archive();
                ArchiveConfig.Item it = ArchiveConfig.byId(cfg.rules, matchedRule.id);
                if (it != null) {
                  FilingRules.Rule r = FilingRules.read(it);
                  r.categoryId = cat.id;
                  FilingRules.write(r, it);
                  settings.saveArchiveEdited(cfg);
                  Ui.toast(this, "Regel angepasst");
                }
                doSave(date);
              })
          .setNegativeButton(
              "Nur dieses Mal",
              (d, w) -> {
                learnFiling = false;
                doSave(date);
              })
          .setCancelable(false)
          .show();
      return;
    }
    // Bekannte Dokumentart: das merkt sich die App von selbst, genauer als eine Regel je Absender
    if (recognized != null && recognized.kind != null && !recognized.kind.generic) {
      doSave(date);
      return;
    }
    String key = SenderRules.normalize(sender);
    if (settings.isRuleDeclined(key) || cat.name.toLowerCase(java.util.Locale.GERMAN).contains("eingang")) {
      doSave(date);
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Immer so ablegen?")
        .setMessage(
            "Dokumente von „" + sender + "“ künftig immer nach\n\n" + config.displayPath(cat)
                + "\n\nlegen? Den Dokumenttyp erkennt die App weiterhin selbst.\n\nDie Regel kannst du jederzeit unter"
                + " Einstellungen → Ablage-Profil ändern.")
        .setPositiveButton(
            "Ja, immer",
            (d, w) -> {
              ArchiveConfig cfg = settings.archive();
              FilingRules.Rule r = new FilingRules.Rule();
              r.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, sender));
              r.categoryId = cat.id;
              r.name = sender;
              FilingRules.add(cfg, r);
              settings.saveArchiveEdited(cfg);
              config = cfg;
              Ui.toast(this, "Regel angelegt");
              doSave(date);
            })
        .setNegativeButton(
            "Nein",
            (d, w) -> {
              settings.declineRule(key);
              doSave(date);
            })
        .setNeutralButton(
            "Nie fragen",
            (d, w) -> {
              settings.setAskRules(false);
              doSave(date);
            })
        .setCancelable(false)
        .show();
  }

  /** Ablage merken: je Absender und genauer je Absender und Dokumentart, mit Betreff-Muster. */
  private void learnFiling(
      DocRecord rec, ArchiveConfig.Item profile, ArchiveConfig.Item category, ArchiveConfig.Item type) {
    String now = java.time.Instant.now().toString();
    SenderRules rules = settings.rules();
    rules.learn(rec.sender, profile.id, category.id, type.id, now);
    Classifier.Result r = recognized;
    if (r == null && !fullText.trim().isEmpty()) {
      // Nachtraeglich bearbeitet: Dokumentart aus dem gespeicherten Text
      r =
          Classifier.analyze(
              fullText, LocalDate.now(), config.profileNames(), null, config, rules.offKinds(), slip);
    }
    if (r != null && r.kind != null) {
      SenderRules.Rule old = rules.findKind(rec.sender, r.kind.name);
      String template = old == null ? "" : old.subject;
      boolean typed = !rec.subject.equals(suggestedSubject);
      if (typed && (r.kind.periodic() || !r.kind.generic)) {
        template = Rulebook.template(rec.subject, r.period, parseDate(rec.date));
      }
      rules.learnKind(
          rec.sender, r.kind, profile.id, category.id, category.name, type.id, template, now);
      AppLog.i(this, "Gemerkt: " + r.kind.name + " → " + config.displayPath(category));
    }
    settings.saveRules(rules, true);
  }

  private void doSave(LocalDate date) {
    if (saving) return;
    saving = true;
    Ui.enable(saveButton, false);
    status.setText("Speichern…");

    DocRecord rec = editing != null ? editing : new DocRecord();
    String oldCategoryId = rec.categoryId;
    if (rec.id == null) {
      rec.id = UUID.randomUUID().toString();
      rec.created = System.currentTimeMillis();
    }
    ArchiveConfig.Item profile = profileItems.get(Math.max(0, profileSpinner.getSelectedItemPosition()));
    ArchiveConfig.Item category = selectedCategory();
    ArchiveConfig.Item type = selectedType();
    rec.profileId = profile.id;
    rec.profile = profile.name;
    rec.categoryId = category.id;
    rec.category = category.name;
    if (editing == null && keepPlace && !sourceFolderId.isEmpty()) {
      rec.keepFolderId = sourceFolderId;
      rec.keepFolderPath = sourceFolderPath;
    } else if (editing != null && !rec.keepFolderId.isEmpty() && !category.id.equals(oldCategoryId)) {
      // anderer Ordner gewaehlt: ab jetzt nach dem Ablage-Profil ablegen
      rec.keepFolderId = "";
      rec.keepFolderPath = "";
    }
    rec.typeId = type.id;
    rec.docType = type.name;
    rec.date = date.toString();
    rec.sender = senderField.getText().toString().trim();
    rec.subject = subjectField.getText().toString().trim();
    String slot = slotField.getText().toString().trim();
    rec.amount = slotKey.equals("amount") ? slot : "";
    rec.course = slotKey.equals("course") ? slot : "";
    rec.reference = slotKey.equals("reference") ? slot : "";
    rec.extras.clear();
    for (Map.Entry<String, EditText> e : extraFields.entrySet()) {
      String v = e.getValue().getText().toString().trim();
      if (!v.isEmpty()) rec.extras.put(e.getKey(), v);
    }
    String manual = Classifier.manualFileName(fileNameField.getText().toString());
    rec.manualName = manualName && !manual.isEmpty();
    rec.fileName = rec.manualName ? manual : autoFileName(date);
    rec.quality = settings.quality();
    String oldDue = rec.due;
    String oldState = rec.state;
    boolean oldTax = rec.tax;
    rec.due = parseDate(dueField.getText().toString()) != null ? dueField.getText().toString().trim() : "";
    rec.state = DocRecord.STATES[Math.max(0, stateSpinner.getSelectedItemPosition())];
    rec.tax = taxSwitch.isChecked();
    if (!rec.due.equals(oldDue)) rec.reminded = 0;
    if (rec.isUploaded() && (!rec.due.equals(oldDue) || !rec.state.equals(oldState) || rec.tax != oldTax)) {
      rec.metaDirty = true;
    }
    settings.setLastProfileId(profile.id);
    if (newType != null && type == newType) {
      ArchiveConfig cfg = settings.archive();
      if (ArchiveConfig.byName(cfg.types, type.name) == null) {
        cfg.types.add(type);
        settings.saveArchiveEdited(cfg);
        AppLog.i(this, "Dokumenttyp ergänzt: " + type.name);
      }
    }
    if (!rec.sender.isEmpty()) {
      // Lernende Zuordnung: beim naechsten Dokument dieses Absenders vorschlagen
      if (learnFiling) learnFiling(rec, profile, category, type);
      // Kurzname gelernt: erkannt "Musterfirma Technik GmbH", eingetragen "Musterfirma"
      ArchiveConfig cfg = settings.archive();
      boolean learned = false;
      if (editing == null && !detectedSender.isEmpty()) {
        if (SenderNames.learn(cfg, rec.sender, detectedSender)) {
          learned = true;
          AppLog.i(this, "Absender-Kurzname gemerkt: " + detectedSender + " → " + rec.sender);
        }
      }
      // USt-IdNr. und Internet-Adresse merken: damit wird der Absender sicher wiedererkannt
      if (SenderNames.learnMarks(cfg, rec.sender, fullText)) {
        learned = true;
        AppLog.i(this, "Merkmale gemerkt für: " + rec.sender);
      }
      if (learned) settings.saveArchiveEdited(cfg);
    }
    // Liegt schon in Drive/auf dem NAS (auch wenn der Status haengt): wie abgelegt behandeln
    boolean filed = rec.isUploaded() || !rec.driveFileId.isEmpty() || !rec.nasPath.isEmpty();
    if (editing != null && !filed) {
      // nach dem Bearbeiten erneut versuchen (z. B. nach einem Fehler)
      rec.status = DocRecord.WAITING;
      rec.message = "";
    }
    // Schon abgelegt: Datei in Drive/auf dem NAS verschieben, umbenennen, Metadaten neu schreiben
    final boolean relocate = editing != null && filed;
    if (relocate) {
      rec.relocate = true;
      rec.metaDirty = true;
    }

    worker.execute(
        () -> {
          try {
            File dir = Store.docsDir(this);
            if (editing == null) {
              File pdf = new File(dir, rec.id + ".pdf");
              if (importedPdf != null) {
                Files.copy(importedPdf.toPath(), pdf.toPath(), StandardCopyOption.REPLACE_EXISTING);
                importedPdf.delete();
                rec.original = true;
                rec.sourceDriveId = sourceDriveId;
                rec.pages = PdfBuilder.pageCount(pdf);
              } else {
                PdfBuilder.build(this, pageFiles, texts, pdf, rec);
                rec.pages = pageFiles.size();
                File session = pageFiles.isEmpty() ? null : pageFiles.get(0).getParentFile();
                ScanActivity.deleteDir(session);
              }
              File txt = new File(dir, rec.id + ".txt");
              Store.writeText(txt, fullText);
              rec.textPath = txt.getAbsolutePath();
              rec.localPath = pdf.getAbsolutePath();
              rec.sizeBytes = pdf.length();
              rec.status = DocRecord.WAITING;
              rec.message = "";
            } else if (!rec.original && !rec.isUploaded() && !rec.localPath.isEmpty()) {
              // Geaenderte Angaben auch in die PDF-Metadaten schreiben (vor dem Upload)
              File pdf = new File(rec.localPath);
              if (pdf.exists()) {
                try {
                  PdfBuilder.updateMetadata(this, pdf, rec);
                  rec.sizeBytes = pdf.length();
                } catch (Exception e) {
                  AppLog.e(this, "PDF-Metadaten nicht aktualisiert: " + rec.fileName, e);
                }
              }
            }
            Store.put(this, rec);
            AppLog.i(this, "Gespeichert: " + rec.fileName);
            if (settings.autoUpload() || relocate) UploadWorker.enqueue(this);
            ui(
                () -> {
                  Ui.toast(
                      this,
                      relocate
                          ? "Gespeichert. Die Ablage wird angepasst (verschieben/umbenennen)."
                          : settings.driveConnected()
                              ? "Gespeichert. Wird zu Google Drive übertragen."
                              : "Gespeichert. Google Drive in den Einstellungen verbinden.");
                  finishAndContinue();
                });
          } catch (Throwable t) {
            AppLog.e(this, "Speichern fehlgeschlagen", t);
            ui(
                () -> {
                  saving = false;
                  Ui.enable(saveButton, true);
                  status.setText("Speichern fehlgeschlagen: " + t.getMessage());
                });
          }
        });
  }

  private void confirmDiscard() {
    if (saving) return;
    if (editing != null) {
      finish();
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Dokument verwerfen?")
        .setMessage("Die gescannten Seiten werden gelöscht.")
        .setPositiveButton(
            "Verwerfen",
            (d, w) -> {
              if (!pageFiles.isEmpty()) ScanActivity.deleteDir(pageFiles.get(0).getParentFile());
              if (importedPdf != null) importedPdf.delete();
              finishAndContinue();
            })
        .setNegativeButton("Zurück", null)
        .show();
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    worker.shutdown();
  }
}
