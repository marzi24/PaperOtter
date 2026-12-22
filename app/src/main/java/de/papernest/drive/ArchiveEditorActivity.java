package de.papernest.drive;

import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import com.google.android.material.button.MaterialButton;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Ablage-Profil bearbeiten: Ordnerbaum, Regeln "Wenn ..., dann ...", Absender-Kurznamen,
 * Dokumenttypen, Profile und Namensschema. Dazu: Struktur aus dem Speicherort einlesen, Vorlage
 * laden, Profil exportieren und importieren.
 *
 * <p>Gearbeitet wird an einer Kopie. Erst "Speichern" prueft und uebernimmt die Aenderungen; danach
 * werden sie mit der Archiv.json im Speicherort zusammengefuehrt.
 */
public class ArchiveEditorActivity extends AppCompatActivity {

  private static final int TAB_FOLDERS = 0;
  private static final int TAB_RULES = 1;
  private static final int TAB_SENDERS = 2;
  private static final int TAB_TYPES = 3;
  private static final int TAB_PROFILES = 4;
  private static final String[] TAB_NAMES = {"Ordner", "Regeln", "Absender", "Typen", "Profile"};

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private Settings settings;
  private ArchiveConfig work;
  private boolean changed;
  private int tab = TAB_FOLDERS;
  /** Aufgeklappte Ordner (UUIDs). */
  private final Set<String> expanded = new HashSet<>();

  private LinearLayout list;
  private TextView info;
  private final List<MaterialButton> tabButtons = new ArrayList<>();

  private final ActivityResultLauncher<String> exportLauncher =
      registerForActivityResult(
          new ActivityResultContracts.CreateDocument("application/json"), this::writeExport);
  private final ActivityResultLauncher<String[]> importLauncher =
      registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::readImport);

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setTitle("Ablage-Profil");
    settings = new Settings(this);
    work = settings.archive().copy();
    buildUi();
    refresh();
    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                leave();
              }
            });
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.shutdownNow();
  }

  /** Struktur wird gerade eingelesen (dann nicht speichern/schliessen). */
  private boolean importRunning;

  // ------------------------------------------------------------------ Aufbau

  private void buildUi() {
    LinearLayout root = Ui.column(this, 16);

    HorizontalScrollView hs = new HorizontalScrollView(this);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout tabs = Ui.row(this);
    for (int i = 0; i < TAB_NAMES.length; i++) {
      final int t = i;
      MaterialButton b = Ui.outlineButton(this, TAB_NAMES[i], v -> selectTab(t));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      if (i > 0) lp.leftMargin = Ui.dp(this, 6);
      tabs.addView(b, lp);
      tabButtons.add(b);
    }
    hs.addView(tabs);
    root.addView(hs);

    LinearLayout actions = Ui.row(this);
    actions.addView(Ui.outlineButton(this, "Einlesen", v -> askImportStructure()), Ui.weight(1));
    LinearLayout.LayoutParams lp1 = Ui.weight(1);
    lp1.leftMargin = Ui.dp(this, 6);
    actions.addView(Ui.outlineButton(this, "Dateinamen", v -> editGlobalScheme()), lp1);
    LinearLayout.LayoutParams lp2 = Ui.weight(1);
    lp2.leftMargin = Ui.dp(this, 6);
    actions.addView(Ui.outlineButton(this, "Mehr …", v -> moreMenu()), lp2);
    root.addView(actions);

    info = Ui.text(this, "", 13);
    info.setTextColor(Ui.secondaryText(this));
    info.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
    root.addView(info);

    ScrollView sv = new ScrollView(this);
    list = Ui.column(this, 0);
    sv.addView(list);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

    LinearLayout bottom = Ui.row(this);
    bottom.addView(Ui.outlineButton(this, "+ Neu", v -> addItem()), Ui.weight(1));
    LinearLayout.LayoutParams lp = Ui.weight(1.4f);
    lp.leftMargin = Ui.dp(this, 8);
    bottom.addView(Ui.button(this, "Speichern", v -> save()), lp);
    root.addView(bottom, Ui.margins(this, 8, 0));

    setContentView(root);
  }

  private void selectTab(int t) {
    tab = t;
    refresh();
  }

  private void markChanged() {
    changed = true;
    refresh();
  }

  private void refresh() {
    for (int i = 0; i < tabButtons.size(); i++) {
      MaterialButton b = tabButtons.get(i);
      b.setAlpha(i == tab ? 1f : 0.6f);
      b.setTypeface(i == tab ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }
    list.removeAllViews();
    switch (tab) {
      case TAB_RULES:
        info.setText(
            "Wenn alle Bedingungen passen, schlägt die App den Ordner vor. Die oberste passende Regel"
                + " gewinnt (mit ▲▼ sortieren). Regeln entstehen auch beim Speichern über „Immer so"
                + " ablegen?“.");
        refreshRules();
        break;
      case TAB_SENDERS:
        info.setText(
            "Kurznamen erscheinen im Dateinamen und gelten in Regeln für alle Schreibweisen."
                + " Neue Schreibweisen lernt die App, wenn du beim Prüfen den erkannten Absender"
                + " änderst (z. B. „Musterfirma Technik GmbH“ → „Musterfirma“).");
        refreshSenders();
        break;
      case TAB_TYPES:
        info.setText(
            "Zusatzfelder erscheinen beim Prüfen unter „Erweiterte Felder“. Lernunterlagen zeigen"
                + " „Autor“ und „Titel oder Thema“.");
        refreshSimple(work.types);
        break;
      case TAB_PROFILES:
        info.setText(
            "Profile sind Personen (z. B. Alex, Kim). Sie werden zu Ordnern, wenn „Ordner je"
                + " Profil“ an ist oder ein Ordner „Pro Person“ unterteilt. Höchstens "
                + ArchiveConfig.MAX_PROFILES
                + " Profile.");
        refreshSimple(work.profiles);
        break;
      default:
        info.setText(
            work.categories.size()
                + " Ordner · ▸ klappt auf, Ordner antippen zum Bearbeiten. Gibt es im Speicherort"
                + " schon einen Ordner mit diesem Namen, wird er übernommen.");
        refreshFolders();
    }
    setTitle(changed ? "Ablage-Profil •" : "Ablage-Profil");
  }

  // ------------------------------------------------------------------ Ordner

  private void refreshFolders() {
    LinearLayout tools = Ui.row(this);
    tools.addView(
        Ui.outlineButton(
            this,
            "Alle aufklappen",
            v -> {
              for (ArchiveConfig.Item it : work.categories) expanded.add(it.id);
              refresh();
            }),
        Ui.weight(1));
    LinearLayout.LayoutParams lp = Ui.weight(1);
    lp.leftMargin = Ui.dp(this, 6);
    tools.addView(
        Ui.outlineButton(
            this,
            "Alle zuklappen",
            v -> {
              expanded.clear();
              refresh();
            }),
        lp);
    list.addView(tools);

    for (ArchiveConfig.Node n : work.tree()) {
      if (!ancestorsExpanded(n.item)) continue;
      list.addView(folderRow(n));
    }
  }

  private boolean ancestorsExpanded(ArchiveConfig.Item it) {
    List<ArchiveConfig.Item> chain = work.chain(it);
    for (int i = 0; i < chain.size() - 1; i++) if (!expanded.contains(chain.get(i).id)) return false;
    return true;
  }

  private View folderRow(ArchiveConfig.Node n) {
    ArchiveConfig.Item it = n.item;
    LinearLayout r = Ui.row(this);
    r.setPadding(Ui.dp(this, 18 * n.depth), Ui.dp(this, 5), 0, Ui.dp(this, 5));

    boolean kids = work.hasChildren(it);
    TextView toggle = Ui.text(this, kids ? (expanded.contains(it.id) ? "▾" : "▸") : "•", 18);
    toggle.setMinWidth(Ui.dp(this, 30));
    toggle.setAlpha(kids ? 1f : 0.35f);
    if (kids) {
      toggle.setOnClickListener(
          v -> {
            if (!expanded.remove(it.id)) expanded.add(it.id);
            refresh();
          });
    }
    r.addView(toggle);

    LinearLayout texts = Ui.column(this, 0);
    TextView name = Ui.text(this, it.name, n.depth == 0 ? 16 : 15);
    if (n.depth == 0) name.setTypeface(Typeface.DEFAULT_BOLD);
    if (it.hidden) name.setAlpha(0.45f);
    texts.addView(name);
    List<String> badges = new ArrayList<>();
    int si = java.util.Arrays.asList(ArchiveConfig.SUBS).indexOf(it.sub);
    if (si > 0) badges.add(ArchiveConfig.SUB_LABELS[si]);
    if (it.course) badges.add("Kurs");
    if (!it.scheme.isEmpty()) badges.add("Name: " + it.scheme);
    if (it.hidden) badges.add("nicht wählbar");
    int ruleCount = 0;
    for (FilingRules.Rule rule : FilingRules.all(work)) if (rule.categoryId.equals(it.id)) ruleCount++;
    if (ruleCount > 0) badges.add(ruleCount + (ruleCount == 1 ? " Regel" : " Regeln"));
    if (!badges.isEmpty()) {
      TextView b = Ui.text(this, String.join(" · ", badges), 12);
      b.setTextColor(Ui.secondaryText(this));
      texts.addView(b);
    }
    texts.setOnClickListener(v -> editFolder(it));
    r.addView(texts, Ui.weight(1));
    return r;
  }

  private void addFolder(String parentId) {
    EditText name = new EditText(this);
    name.setSingleLine(true);
    name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    name.setHint(parentId.isEmpty() ? "z. B. 13 Haustiere" : "z. B. Nebenkosten");
    LinearLayout wrap = Ui.column(this, 20);
    ArchiveConfig.Item parent = work.category(parentId);
    if (parent != null) {
      TextView where = Ui.text(this, "in " + work.displayPath(parent), 13);
      where.setTextColor(Ui.secondaryText(this));
      wrap.addView(where);
    }
    wrap.addView(name);
    new AlertDialog.Builder(this)
        .setTitle(parentId.isEmpty() ? "Ordner anlegen" : "Unterordner anlegen")
        .setView(wrap)
        .setPositiveButton(
            "Anlegen",
            (d, w) -> {
              try {
                work.addCategory(name.getText().toString(), parentId);
                if (!parentId.isEmpty()) expanded.add(parentId);
                markChanged();
              } catch (ArchiveConfig.InvalidException e) {
                Ui.toast(this, e.getMessage());
              }
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void editFolder(ArchiveConfig.Item it) {
    LinearLayout box = Ui.column(this, 20);
    TextView where = Ui.text(this, work.displayPath(it), 13);
    where.setTextColor(Ui.secondaryText(this));
    box.addView(where);

    box.addView(Ui.label(this, "Name"));
    EditText name = Ui.edit(this, it.name, "");
    box.addView(name);

    box.addView(Ui.label(this, "Automatische Unterordner"));
    int si = Math.max(0, java.util.Arrays.asList(ArchiveConfig.SUBS).indexOf(it.sub));
    Spinner sub = Ui.spinner(this, ArchiveConfig.SUB_LABELS, si);
    box.addView(sub);
    TextView subTip =
        Ui.text(this, "z. B. Lohnabrechnungen › 2026 oder Steuererklärung › Alex › 2025", 12);
    subTip.setTextColor(Ui.secondaryText(this));
    box.addView(subTip);

    SwitchCompat course = switchRow(box, "Kurs-Unterordner (beim Prüfen frei eingeben)", it.course);

    box.addView(Ui.label(this, "Eigener Dateiname (leer = übernehmen)"));
    EditText scheme = Ui.edit(this, it.scheme, work.effectiveScheme(it.parent.isEmpty() ? null : work.category(it.parent)));
    box.addView(scheme);
    TextView preview = Ui.text(this, "", 12);
    preview.setTextColor(Ui.accent(this));
    box.addView(preview);
    Runnable upd =
        () -> {
          String sc = scheme.getText().toString().trim();
          String eff =
              sc.isEmpty()
                  ? work.effectiveScheme(it.parent.isEmpty() ? null : work.category(it.parent))
                  : sc;
          preview.setText("Beispiel: " + NameScheme.example(eff));
        };
    upd.run();
    scheme.addTextChangedListener(Ui.onChange(upd));
    box.addView(
        Ui.outlineButton(this, "Platzhalter einfügen …", v -> pickPlaceholder(scheme)),
        Ui.margins(this, 2, 0));

    SwitchCompat hidden = switchRow(box, "Nicht als Ziel wählbar (Unterordner schon)", it.hidden);

    LinearLayout row1 = Ui.row(this);
    row1.setPadding(0, Ui.dp(this, 10), 0, 0);
    LinearLayout row2 = Ui.row(this);
    box.addView(row1);
    box.addView(row2);

    TextView idView = Ui.text(this, "UUID: " + it.id, 11);
    idView.setTextColor(Ui.secondaryText(this));
    idView.setTextIsSelectable(true);
    idView.setPadding(0, Ui.dp(this, 10), 0, 0);
    box.addView(idView);

    ScrollView sv = new ScrollView(this);
    sv.addView(box);
    AlertDialog dlg =
        new AlertDialog.Builder(this)
            .setTitle("Ordner bearbeiten")
            .setView(sv)
            .setPositiveButton("Übernehmen", null)
            .setNeutralButton("Löschen", null)
            .setNegativeButton("Abbrechen", null)
            .create();

    // Eingaben uebernehmen; false bei Fehler
    java.util.function.BooleanSupplier apply =
        () -> {
          try {
            work.renameCategory(it, name.getText().toString());
            it.sub = ArchiveConfig.SUBS[Math.max(0, sub.getSelectedItemPosition())];
            it.years = ArchiveConfig.SUB_YEAR.equals(it.sub);
            it.course = course.isChecked();
            it.scheme = scheme.getText().toString().trim();
            it.hidden = hidden.isChecked();
            changed = true;
            return true;
          } catch (ArchiveConfig.InvalidException e) {
            Ui.toast(this, e.getMessage());
            return false;
          }
        };

    row1.addView(
        Ui.outlineButton(
            this,
            "▲",
            v -> {
              if (apply.getAsBoolean()) {
                work.moveAmongSiblings(it, -1);
                dlg.dismiss();
                refresh();
              }
            }),
        Ui.weight(1));
    LinearLayout.LayoutParams lpd = Ui.weight(1);
    lpd.leftMargin = Ui.dp(this, 6);
    row1.addView(
        Ui.outlineButton(
            this,
            "▼",
            v -> {
              if (apply.getAsBoolean()) {
                work.moveAmongSiblings(it, 1);
                dlg.dismiss();
                refresh();
              }
            }),
        lpd);
    row2.addView(
        Ui.outlineButton(
            this,
            "+ Unterordner",
            v -> {
              if (apply.getAsBoolean()) {
                dlg.dismiss();
                addFolder(it.id);
              }
            }),
        Ui.weight(1));
    LinearLayout.LayoutParams lpm = Ui.weight(1);
    lpm.leftMargin = Ui.dp(this, 6);
    row2.addView(
        Ui.outlineButton(
            this,
            "Verschieben …",
            v -> {
              if (!apply.getAsBoolean()) return;
              dlg.dismiss();
              pickFolder(
                  "Verschieben nach …",
                  true,
                  target -> {
                    try {
                      work.moveCategory(it, target == null ? "" : target.id);
                      if (target != null) expanded.add(target.id);
                      markChanged();
                    } catch (ArchiveConfig.InvalidException e) {
                      Ui.toast(this, e.getMessage());
                    }
                  });
            }),
        lpm);

    dlg.setOnShowListener(
        x -> {
          dlg.getButton(AlertDialog.BUTTON_POSITIVE)
              .setOnClickListener(
                  v -> {
                    if (apply.getAsBoolean()) {
                      dlg.dismiss();
                      refresh();
                    }
                  });
          dlg.getButton(AlertDialog.BUTTON_NEUTRAL)
              .setOnClickListener(
                  v -> {
                    dlg.dismiss();
                    confirmDeleteFolder(it);
                  });
        });
    dlg.show();
  }

  private void confirmDeleteFolder(ArchiveConfig.Item it) {
    if (work.hasChildren(it)) {
      Ui.toast(this, "Erst die Unterordner löschen oder verschieben.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Ordner „" + it.name + "“ löschen?")
        .setMessage(
            "Der Ordner verschwindet aus dem Ablage-Profil. Der Ordner im Speicherort und die"
                + " Dokumente darin bleiben unverändert. Regeln, die hierhin ablegen, greifen nicht"
                + " mehr. Wirksam nach „Speichern“.")
        .setPositiveButton(
            "Löschen",
            (d, w) -> {
              try {
                work.removeCategory(it);
                markChanged();
              } catch (ArchiveConfig.InvalidException e) {
                Ui.toast(this, e.getMessage());
              }
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  /** Ordner aus dem Baum waehlen (mit Suche). {@code allowTop}: Eintrag "Oberste Ebene". */
  private void pickFolder(String title, boolean allowTop, Consumer<ArchiveConfig.Item> done) {
    LinearLayout box = Ui.column(this, 16);
    EditText search = Ui.edit(this, "", "Suchen …");
    search.setSingleLine(true);
    box.addView(search);
    ListView lv = new ListView(this);
    box.addView(lv, new LinearLayout.LayoutParams(-1, Ui.dp(this, 420)));
    List<ArchiveConfig.Item> shown = new ArrayList<>();
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
    lv.setAdapter(adapter);
    List<ArchiveConfig.Node> tree = work.tree();
    Runnable filter =
        () -> {
          String q = FilingRules.fold(search.getText().toString());
          adapter.clear();
          shown.clear();
          if (allowTop && q.isEmpty()) {
            adapter.add("⤒ Oberste Ebene");
            shown.add(null);
          }
          for (ArchiveConfig.Node n : tree) {
            String path = work.displayPath(n.item);
            if (!q.isEmpty() && !FilingRules.fold(path).contains(q)) continue;
            if (q.isEmpty()) {
              StringBuilder sb = new StringBuilder();
              for (int k = 0; k < n.depth; k++) sb.append("      ");
              adapter.add(sb + (n.depth > 0 ? "└ " : "") + n.item.name);
            } else {
              adapter.add(path);
            }
            shown.add(n.item);
          }
          adapter.notifyDataSetChanged();
        };
    filter.run();
    search.addTextChangedListener(Ui.onChange(filter));
    AlertDialog dlg =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Abbrechen", null)
            .create();
    lv.setOnItemClickListener(
        (p, v, pos, id) -> {
          dlg.dismiss();
          done.accept(shown.get(pos));
        });
    dlg.show();
  }

  // ------------------------------------------------------------------ Regeln

  private void refreshRules() {
    List<FilingRules.Rule> rules = FilingRules.all(work);
    if (rules.isEmpty()) {
      TextView t =
          Ui.text(
              this,
              "Noch keine Regeln. Lege mit „+ Neu“ eine an oder sag beim Speichern eines Dokuments"
                  + " „Ja, immer“.",
              14);
      t.setPadding(0, Ui.dp(this, 12), 0, 0);
      list.addView(t);
      return;
    }
    for (int i = 0; i < rules.size(); i++) {
      final int index = i;
      FilingRules.Rule rule = rules.get(i);
      LinearLayout r = Ui.row(this);
      r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
      LinearLayout texts = Ui.column(this, 0);
      TextView name =
          Ui.text(this, (i + 1) + ". " + (rule.name.isEmpty() ? FilingRules.suggestName(rule) : rule.name), 15);
      name.setTypeface(Typeface.DEFAULT_BOLD);
      if (!rule.enabled) name.setAlpha(0.45f);
      texts.addView(name);
      TextView desc =
          Ui.text(this, (rule.enabled ? "" : "(aus) ") + FilingRules.describe(work, rule), 12);
      desc.setTextColor(Ui.secondaryText(this));
      texts.addView(desc);
      texts.setOnClickListener(v -> editRule(index));
      r.addView(texts, Ui.weight(1));
      MaterialButton up = smallButton("▲", v -> moveRule(index, -1));
      MaterialButton down = smallButton("▼", v -> moveRule(index, 1));
      Ui.enable(up, index > 0);
      Ui.enable(down, index < rules.size() - 1);
      r.addView(up);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.leftMargin = Ui.dp(this, 4);
      r.addView(down, lp);
      list.addView(r);
    }
  }

  private MaterialButton smallButton(String text, View.OnClickListener l) {
    MaterialButton b = Ui.outlineButton(this, text, l);
    b.setMinWidth(0);
    b.setMinimumWidth(Ui.dp(this, 44));
    return b;
  }

  private void moveRule(int index, int dir) {
    int to = index + dir;
    if (to < 0 || to >= work.rules.size()) return;
    work.rules.add(to, work.rules.remove(index));
    markChanged();
  }

  /** Regel bearbeiten ({@code index} = -1: neue Regel). */
  private void editRule(int index) {
    FilingRules.Rule rule =
        index >= 0 ? FilingRules.read(work.rules.get(index)) : new FilingRules.Rule();
    if (rule.conditions.isEmpty()) rule.conditions.add(new FilingRules.Condition());
    final String[] target = {rule.categoryId};

    LinearLayout box = Ui.column(this, 20);
    box.addView(Ui.label(this, "Name (optional)"));
    EditText name = Ui.edit(this, rule.name, "z. B. Lohnabrechnung Musterfirma");
    box.addView(name);

    box.addView(Ui.title(this, "Wenn …"));
    TextView condTip = Ui.text(this, "Alle Bedingungen müssen passen. Mehrere Wörter mit Komma = eines davon.", 12);
    condTip.setTextColor(Ui.secondaryText(this));
    box.addView(condTip);
    LinearLayout conds = Ui.column(this, 0);
    box.addView(conds);
    List<Spinner> fieldViews = new ArrayList<>();
    List<EditText> valueViews = new ArrayList<>();
    Consumer<FilingRules.Condition> addCond =
        new Consumer<FilingRules.Condition>() {
          @Override
          public void accept(FilingRules.Condition c) {
            LinearLayout row = Ui.row(ArchiveEditorActivity.this);
            Spinner f =
                Ui.spinner(
                    ArchiveEditorActivity.this,
                    FilingRules.FIELD_LABELS,
                    Math.max(0, FilingRules.indexOf(FilingRules.FIELDS, c.field)));
            row.addView(f, Ui.weight(1));
            EditText v = Ui.edit(ArchiveEditorActivity.this, c.value, "Wert");
            LinearLayout.LayoutParams lp = Ui.weight(1);
            lp.leftMargin = Ui.dp(ArchiveEditorActivity.this, 4);
            row.addView(v, lp);
            MaterialButton del =
                smallButton(
                    "✕",
                    x -> {
                      int i = fieldViews.indexOf(f);
                      if (i >= 0) {
                        fieldViews.remove(i);
                        valueViews.remove(i);
                        conds.removeView(row);
                      }
                    });
            row.addView(del);
            fieldViews.add(f);
            valueViews.add(v);
            conds.addView(row);
          }
        };
    for (FilingRules.Condition c : rule.conditions) addCond.accept(c);
    box.addView(
        Ui.outlineButton(this, "+ Bedingung", v -> addCond.accept(new FilingRules.Condition())),
        Ui.margins(this, 2, 0));

    box.addView(Ui.title(this, "… dann ablegen in"));
    MaterialButton targetButton = Ui.outlineButton(this, "", null);
    Runnable showTarget =
        () -> {
          ArchiveConfig.Item cat = work.category(target[0]);
          targetButton.setText(cat != null ? "📁 " + work.displayPath(cat) : "Ordner wählen …");
        };
    showTarget.run();
    targetButton.setOnClickListener(
        v ->
            pickFolder(
                "Zielordner",
                false,
                cat -> {
                  if (cat != null) target[0] = cat.id;
                  showTarget.run();
                }));
    box.addView(targetButton);

    box.addView(Ui.label(this, "Dokumenttyp"));
    String[] typeNames = new String[work.types.size() + 1];
    typeNames[0] = "— nicht ändern —";
    for (int i = 0; i < work.types.size(); i++) typeNames[i + 1] = work.types.get(i).name;
    Spinner type = Ui.spinner(this, typeNames, ArchiveConfig.indexOf(work.types, rule.typeId) + 1);
    box.addView(type);

    box.addView(Ui.label(this, "Person (Profil)"));
    String[] profNames = new String[work.profiles.size() + 1];
    profNames[0] = "— nicht ändern —";
    for (int i = 0; i < work.profiles.size(); i++) profNames[i + 1] = work.profiles.get(i).name;
    Spinner prof = Ui.spinner(this, profNames, ArchiveConfig.indexOf(work.profiles, rule.profileId) + 1);
    box.addView(prof);

    SwitchCompat enabled = switchRow(box, "Regel aktiv", rule.enabled);

    // Aktuellen Stand aus den Eingaben lesen
    java.util.function.Supplier<FilingRules.Rule> read =
        () -> {
          FilingRules.Rule r = new FilingRules.Rule();
          r.id = rule.id;
          for (int i = 0; i < fieldViews.size(); i++) {
            String v = valueViews.get(i).getText().toString().trim();
            if (v.isEmpty()) continue;
            r.conditions.add(
                new FilingRules.Condition(
                    FilingRules.FIELDS[Math.max(0, fieldViews.get(i).getSelectedItemPosition())], v));
          }
          r.categoryId = target[0];
          int ti = type.getSelectedItemPosition() - 1;
          r.typeId = ti >= 0 ? work.types.get(ti).id : "";
          int pi = prof.getSelectedItemPosition() - 1;
          r.profileId = pi >= 0 ? work.profiles.get(pi).id : "";
          r.enabled = enabled.isChecked();
          String n = name.getText().toString().trim();
          r.name = n.isEmpty() ? FilingRules.suggestName(r) : n;
          return r;
        };

    box.addView(
        Ui.outlineButton(this, "Regel testen (mit gespeicherten Dokumenten)", v -> testRule(read.get())),
        Ui.margins(this, 12, 0));

    ScrollView sv = new ScrollView(this);
    sv.addView(box);
    AlertDialog.Builder b =
        new AlertDialog.Builder(this)
            .setTitle(index >= 0 ? "Regel bearbeiten" : "Neue Regel")
            .setView(sv)
            .setPositiveButton("Übernehmen", null)
            .setNegativeButton("Abbrechen", null);
    if (index >= 0) b.setNeutralButton("Löschen", null);
    AlertDialog dlg = b.create();
    dlg.setOnShowListener(
        x -> {
          dlg.getButton(AlertDialog.BUTTON_POSITIVE)
              .setOnClickListener(
                  v -> {
                    FilingRules.Rule r = read.get();
                    if (r.conditions.isEmpty()) {
                      Ui.toast(this, "Mindestens eine Bedingung mit Wert angeben.");
                      return;
                    }
                    if (work.category(r.categoryId) == null) {
                      Ui.toast(this, "Bitte einen Zielordner wählen.");
                      return;
                    }
                    if (index >= 0) FilingRules.write(r, work.rules.get(index));
                    else FilingRules.add(work, r);
                    dlg.dismiss();
                    markChanged();
                  });
          if (index >= 0) {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener(
                    v -> {
                      work.rules.remove(index);
                      dlg.dismiss();
                      markChanged();
                    });
          }
        });
    dlg.show();
  }

  /** Regel gegen die gespeicherten Dokumente pruefen (lokal und aus der Archiv-Ansicht). */
  private void testRule(FilingRules.Rule rule) {
    if (rule.conditions.isEmpty()) {
      Ui.toast(this, "Erst eine Bedingung eingeben.");
      return;
    }
    Ui.toast(this, "Prüfe …");
    ArchiveConfig snapshot = work.copy();
    io.execute(
        () -> {
          List<String> hits = new ArrayList<>();
          int checked = 0;
          Set<String> seen = new HashSet<>();
          for (DocRecord d : Store.all(this)) {
            checked++;
            seen.add(d.id);
            String text = d.textPath.isEmpty() ? "" : Store.readText(d.textPath);
            FilingRules.Input in = new FilingRules.Input(d.sender, text, d.docType, d.subject);
            if (FilingRules.matches(snapshot, rule, in)) hits.add(d.date + " · " + d.fileName);
          }
          for (ArchiveIndex.Entry e : ArchiveActivity.cachedEntries(this)) {
            if (!seen.add(e.id)) continue;
            checked++;
            FilingRules.Input in = new FilingRules.Input(e.sender, "", e.type, e.subject);
            if (FilingRules.matches(snapshot, rule, in)) hits.add(e.date + " · " + e.file);
          }
          final int total = checked;
          runOnUiThread(
              () -> {
                StringBuilder sb = new StringBuilder();
                sb.append(hits.size()).append(" von ").append(total).append(" Dokumenten passen");
                if (total == 0) sb.append("\n\nNoch keine Dokumente zum Testen gespeichert.");
                for (int i = 0; i < Math.min(20, hits.size()); i++) sb.append("\n• ").append(hits.get(i));
                if (hits.size() > 20) sb.append("\n… und ").append(hits.size() - 20).append(" weitere");
                sb.append("\n\nHinweis: Bei schon übertragenen Dokumenten ohne lokalen Text werden nur Absender, Betreff und Typ geprüft.");
                showText("Regel testen", sb.toString());
              });
        });
  }

  // ------------------------------------------------------------------ Absender

  private void refreshSenders() {
    if (work.senders.isEmpty()) {
      TextView t = Ui.text(this, "Noch keine Kurznamen.", 14);
      t.setPadding(0, Ui.dp(this, 12), 0, 0);
      list.addView(t);
      return;
    }
    for (ArchiveConfig.Item it : work.senders) {
      LinearLayout texts = Ui.column(this, 0);
      texts.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
      TextView name = Ui.text(this, it.name, 16);
      name.setTypeface(Typeface.DEFAULT_BOLD);
      texts.addView(name);
      List<String> al = SenderNames.aliases(it);
      TextView b = Ui.text(this, al.isEmpty() ? "keine weiteren Schreibweisen" : String.join(" · ", al), 12);
      b.setTextColor(Ui.secondaryText(this));
      texts.addView(b);
      texts.setOnClickListener(v -> editSender(it));
      list.addView(texts);
    }
  }

  private void editSender(ArchiveConfig.Item existing) {
    LinearLayout box = Ui.column(this, 20);
    box.addView(Ui.label(this, "Kurzname (so erscheint er im Dateinamen)"));
    EditText name = Ui.edit(this, existing != null ? existing.name : "", "z. B. Musterfirma");
    box.addView(name);
    box.addView(Ui.label(this, "Schreibweisen (eine pro Zeile)"));
    EditText aliases =
        Ui.edit(
            this,
            existing != null ? String.join("\n", SenderNames.aliases(existing)) : "",
            "z. B. Musterfirma Technik GmbH");
    aliases.setSingleLine(false);
    aliases.setMinLines(3);
    aliases.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    box.addView(aliases);
    AlertDialog.Builder b =
        new AlertDialog.Builder(this)
            .setTitle(existing != null ? "Absender bearbeiten" : "Absender anlegen")
            .setView(box)
            .setPositiveButton(
                "Übernehmen",
                (d, w) -> {
                  String n = ArchiveConfig.clean(name.getText().toString());
                  if (n.isEmpty()) {
                    Ui.toast(this, "Kurzname fehlt");
                    return;
                  }
                  ArchiveConfig.Item other = ArchiveConfig.byName(work.senders, n);
                  if (other != null && other != existing) {
                    Ui.toast(this, "Kurzname gibt es schon: " + n);
                    return;
                  }
                  ArchiveConfig.Item it = existing;
                  if (it == null) {
                    it = new ArchiveConfig.Item(ArchiveConfig.newId(), n, null);
                    work.senders.add(it);
                  }
                  it.name = n;
                  List<String> al = new ArrayList<>();
                  for (String line : aliases.getText().toString().split("\n")) al.add(line.trim());
                  SenderNames.setAliases(it, al);
                  markChanged();
                })
            .setNegativeButton("Abbrechen", null);
    if (existing != null) {
      b.setNeutralButton(
          "Löschen",
          (d, w) -> {
            work.senders.remove(existing);
            markChanged();
          });
    }
    b.show();
  }

  // ------------------------------------------------------------------ Typen und Profile

  private void refreshSimple(List<ArchiveConfig.Item> items) {
    for (int i = 0; i < items.size(); i++) list.addView(simpleRow(items, i));
  }

  private View simpleRow(List<ArchiveConfig.Item> items, int index) {
    ArchiveConfig.Item it = items.get(index);
    LinearLayout r = Ui.row(this);
    r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
    LinearLayout texts = Ui.column(this, 0);
    TextView name = Ui.text(this, it.name, 16);
    name.setTypeface(Typeface.DEFAULT_BOLD);
    if (it.hidden) name.setAlpha(0.45f);
    texts.addView(name);
    List<String> badges = new ArrayList<>();
    if (it.hidden) badges.add("ausgeblendet");
    if (tab == TAB_TYPES && it.education) badges.add("Lernunterlage");
    if (tab == TAB_TYPES && !it.extra.isEmpty()) badges.add("Felder: " + String.join(", ", it.extra));
    if (!badges.isEmpty()) {
      TextView b = Ui.text(this, String.join(" · ", badges), 12);
      b.setTextColor(Ui.secondaryText(this));
      texts.addView(b);
    }
    texts.setOnClickListener(v -> editSimple(items, index));
    r.addView(texts, Ui.weight(1));
    MaterialButton up = smallButton("▲", v -> moveSimple(items, index, -1));
    MaterialButton down = smallButton("▼", v -> moveSimple(items, index, 1));
    Ui.enable(up, index > 0);
    Ui.enable(down, index < items.size() - 1);
    r.addView(up);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
    lp.leftMargin = Ui.dp(this, 4);
    r.addView(down, lp);
    return r;
  }

  private void moveSimple(List<ArchiveConfig.Item> items, int index, int dir) {
    int to = index + dir;
    if (to < 0 || to >= items.size()) return;
    items.add(to, items.remove(index));
    markChanged();
  }

  private void addItem() {
    switch (tab) {
      case TAB_FOLDERS:
        addFolder("");
        return;
      case TAB_RULES:
        editRule(-1);
        return;
      case TAB_SENDERS:
        editSender(null);
        return;
      default:
        break;
    }
    EditText name = new EditText(this);
    name.setSingleLine(true);
    name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    name.setHint("Name");
    LinearLayout wrap = Ui.column(this, 20);
    wrap.addView(name);
    new AlertDialog.Builder(this)
        .setTitle(tab == TAB_TYPES ? "Dokumenttyp anlegen" : "Profil anlegen")
        .setView(wrap)
        .setPositiveButton(
            "Anlegen",
            (d, w) -> {
              try {
                ArchiveConfig.Item it =
                    tab == TAB_PROFILES
                        ? work.addProfile(name.getText().toString())
                        : ArchiveConfig.add(work.types, name.getText().toString());
                if (tab == TAB_TYPES) {
                  // "Referenz" gibt es schon als eigenes Feld beim Pruefen
                  it.extra.add("Anmerkung");
                }
                markChanged();
                List<ArchiveConfig.Item> l = tab == TAB_PROFILES ? work.profiles : work.types;
                editSimple(l, l.size() - 1);
              } catch (ArchiveConfig.InvalidException e) {
                Ui.toast(this, e.getMessage());
              }
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void editSimple(List<ArchiveConfig.Item> items, int index) {
    ArchiveConfig.Item it = items.get(index);
    boolean isType = items == work.types;
    LinearLayout box = Ui.column(this, 20);
    box.addView(Ui.label(this, "Name"));
    EditText name = Ui.edit(this, it.name, "");
    box.addView(name);
    SwitchCompat education = null;
    EditText extra = null;
    if (isType) {
      education = switchRow(box, "Lernunterlage", it.education);
      box.addView(Ui.label(this, "Zusatzfelder (mit Komma getrennt)"));
      extra = Ui.edit(this, String.join(", ", it.extra), "z. B. Vertragsnummer, Vertragsende");
      box.addView(extra);
    }
    SwitchCompat hidden = switchRow(box, "Ausblenden (nicht mehr zur Auswahl)", it.hidden);
    TextView idView = Ui.text(this, "UUID: " + it.id, 11);
    idView.setTextColor(Ui.secondaryText(this));
    idView.setTextIsSelectable(true);
    idView.setPadding(0, Ui.dp(this, 10), 0, 0);
    box.addView(idView);
    ScrollView sv = new ScrollView(this);
    sv.addView(box);
    final SwitchCompat fEducation = education;
    final EditText fExtra = extra;
    AlertDialog.Builder dlg =
        new AlertDialog.Builder(this)
            .setTitle(isType ? "Dokumenttyp bearbeiten" : "Profil bearbeiten")
            .setView(sv);
    if (items.size() > 1) {
      dlg.setNeutralButton(
          "Löschen",
          (d, w) ->
              new AlertDialog.Builder(this)
                  .setTitle("„" + it.name + "“ löschen?")
                  .setMessage(
                      "Der Eintrag verschwindet aus der Auswahl. Ordner und Dokumente bleiben"
                          + " unverändert. Wirksam nach „Speichern“.")
                  .setPositiveButton(
                      "Löschen",
                      (d2, w2) -> {
                        try {
                          ArchiveConfig.remove(items, index);
                          markChanged();
                        } catch (ArchiveConfig.InvalidException e) {
                          Ui.toast(this, e.getMessage());
                        }
                      })
                  .setNegativeButton("Abbrechen", null)
                  .show());
    }
    dlg.setPositiveButton(
            "Übernehmen",
            (d, w) -> {
              try {
                ArchiveConfig.rename(items, index, name.getText().toString());
                if (fEducation != null) it.education = fEducation.isChecked();
                if (fExtra != null) {
                  it.extra.clear();
                  for (String e : fExtra.getText().toString().split(",")) {
                    String c = ArchiveConfig.clean(e);
                    if (!c.isEmpty() && !it.extra.contains(c)) it.extra.add(c);
                  }
                }
                it.hidden = hidden.isChecked();
                markChanged();
              } catch (ArchiveConfig.InvalidException e) {
                Ui.toast(this, e.getMessage());
              }
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  // ------------------------------------------------------------------ Namensschema

  private void editGlobalScheme() {
    LinearLayout box = Ui.column(this, 20);
    TextView tip =
        Ui.text(
            this,
            "Gilt für alle Ordner ohne eigenes Schema. Platzhalter werden beim Speichern ersetzt,"
                + " leere fallen weg.",
            13);
    tip.setTextColor(Ui.secondaryText(this));
    box.addView(tip);
    EditText scheme =
        Ui.edit(this, work.nameScheme.isEmpty() ? ArchiveConfig.DEFAULT_SCHEME : work.nameScheme, "");
    box.addView(scheme);
    TextView preview = Ui.text(this, "", 13);
    preview.setTextColor(Ui.accent(this));
    box.addView(preview);
    Runnable upd = () -> preview.setText("Beispiel: " + NameScheme.example(scheme.getText().toString()));
    upd.run();
    scheme.addTextChangedListener(Ui.onChange(upd));
    box.addView(Ui.label(this, "Schnellauswahl"));
    for (String p : NameScheme.PRESETS) {
      box.addView(Ui.outlineButton(this, p, v -> scheme.setText(p)), Ui.margins(this, 0, 0));
    }
    box.addView(
        Ui.outlineButton(this, "Platzhalter einfügen …", v -> pickPlaceholder(scheme)),
        Ui.margins(this, 6, 0));
    ScrollView sv = new ScrollView(this);
    sv.addView(box);
    new AlertDialog.Builder(this)
        .setTitle("Dateinamen")
        .setView(sv)
        .setPositiveButton(
            "Übernehmen",
            (d, w) -> {
              String s = scheme.getText().toString().trim();
              work.nameScheme = s.equals(ArchiveConfig.DEFAULT_SCHEME) ? "" : s;
              markChanged();
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void pickPlaceholder(EditText field) {
    String[] labels = new String[NameScheme.PLACEHOLDERS.length];
    for (int i = 0; i < labels.length; i++) {
      labels[i] = NameScheme.PLACEHOLDERS[i][0] + "  –  " + NameScheme.PLACEHOLDERS[i][1];
    }
    new AlertDialog.Builder(this)
        .setTitle("Platzhalter")
        .setItems(
            labels,
            (d, w) -> {
              String ph = NameScheme.PLACEHOLDERS[w][0];
              int pos = Math.max(0, field.getSelectionStart());
              String t = field.getText().toString();
              String before = t.substring(0, Math.min(pos, t.length()));
              String after = t.substring(Math.min(pos, t.length()));
              String ins = (before.isEmpty() || before.endsWith(" ") ? "" : " ") + ph + (after.startsWith(" ") || after.isEmpty() ? "" : " ");
              field.setText(before + ins + after);
              field.setSelection(Math.min(field.getText().length(), before.length() + ins.length()));
            })
        .show();
  }

  // ------------------------------------------------------------------ Einlesen, Vorlage, Export

  private void askImportStructure() {
    List<String> targets = new ArrayList<>();
    if (settings.useDrive()) targets.add(Settings.DRIVE);
    if (settings.useNas() && settings.nasConfigured()) targets.add(Settings.NAS);
    if (targets.isEmpty()) {
      Ui.toast(this, "Erst einen Speicherort in den Einstellungen einrichten.");
      return;
    }
    LinearLayout box = Ui.column(this, 20);
    TextView tip =
        Ui.text(
            this,
            "Liest die Ordner im Zielordner ein und übernimmt sie ins Ablage-Profil. Ordner, die"
                + " nicht als Ziel dienen sollen, kannst du danach auf „nicht wählbar“ stellen.",
            13);
    tip.setTextColor(Ui.secondaryText(this));
    box.addView(tip);
    Spinner where = null;
    if (targets.size() > 1) {
      box.addView(Ui.label(this, "Speicherort"));
      where = Ui.spinner(this, new String[] {"Google Drive", "NAS"}, 0);
      box.addView(where);
    }
    box.addView(Ui.label(this, "Wie tief?"));
    Spinner depth =
        Ui.spinner(
            this, new String[] {"2 Ebenen", "3 Ebenen (empfohlen)", "4 Ebenen", "Alle Ebenen"}, 1);
    box.addView(depth);
    final Spinner fWhere = where;
    new AlertDialog.Builder(this)
        .setTitle("Struktur einlesen")
        .setView(box)
        .setPositiveButton(
            "Ergänzen",
            (d, w) ->
                runImport(
                    fWhere == null ? targets.get(0) : targets.get(fWhere.getSelectedItemPosition()),
                    depthOf(depth.getSelectedItemPosition()),
                    false))
        .setNeutralButton(
            "Ersetzen",
            (d, w) ->
                runImport(
                    fWhere == null ? targets.get(0) : targets.get(fWhere.getSelectedItemPosition()),
                    depthOf(depth.getSelectedItemPosition()),
                    true))
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  /** Auswahl im Dialog → Tiefe (letzter Eintrag = alle Ebenen). */
  private static int depthOf(int position) {
    return position >= 3 ? ALL_LEVELS : position + 2;
  }

  /** "Alle Ebenen": praktisch unbegrenzt (Schutz gegen Endlosschleifen). */
  private static final int ALL_LEVELS = 40;

  private void runImport(String target, int maxDepth, boolean replace) {
    if (!Settings.NAS.equals(target) && settings.rootFolderId().isEmpty()) {
      askRootFolder();
      return;
    }
    if (importRunning) {
      Ui.toast(this, "Einlesen läuft schon …");
      return;
    }
    importRunning = true;
    Ui.toast(this, "Ordner werden eingelesen …");
    io.execute(
        () -> {
          try {
            List<StructureImport.Folder> top = new ArrayList<>();
            int[] budget = {ArchiveConfig.MAX_CATEGORIES};
            if (Settings.NAS.equals(target)) {
              try (Nas nas = new Nas(settings)) {
                readNas(nas, "", top, 1, maxDepth, budget);
              }
            } else {
              String root = settings.rootFolderId();
              if (root.isEmpty()) {
                throw new IllegalStateException("Erst in den Einstellungen einen Zielordner in Drive wählen.");
              }
              DriveApi api = new DriveApi(DriveAuth.tokenBlocking(this));
              // alle Ordner mit einer Abfrage holen, dann den Baum ab dem Zielordner bauen
              Map<String, List<DriveApi.Item>> children = new HashMap<>();
              for (DriveApi.Item f : api.listAllFoldersAnyOwner()) {
                children.computeIfAbsent(f.parent, k -> new ArrayList<>()).add(f);
              }
              readDriveTree(children, root, top, 1, maxDepth, budget, new HashSet<>());
            }
            final boolean cut = budget[0] <= 0;
            runOnUiThread(
                () -> {
                  importRunning = false;
                  if (isFinishing() || isDestroyed()) return;
                  applyImport(top, replace);
                  if (cut) {
                    new AlertDialog.Builder(this)
                        .setTitle("Sehr viele Ordner")
                        .setMessage(
                            "Es wurden nur die ersten "
                                + ArchiveConfig.MAX_CATEGORIES
                                + " Ordner übernommen. Tiefer liegende Ordner fehlen eventuell.")
                        .setPositiveButton("OK", null)
                        .show();
                  }
                });
          } catch (Exception e) {
            AppLog.e(this, "Struktur einlesen fehlgeschlagen", e);
            runOnUiThread(
                () -> {
                  importRunning = false;
                  // Editor schon geschlossen: kein Fenster mehr zeigen (sonst Absturz)
                  if (isFinishing() || isDestroyed()) return;
                  new AlertDialog.Builder(this)
                      .setTitle("Einlesen fehlgeschlagen")
                      .setMessage(
                          String.valueOf(e.getMessage())
                              + "\n\nPrüfe die Internetverbindung und versuche es noch einmal.")
                      .setPositiveButton("OK", null)
                      .show();
                });
          }
        });
  }

  /** Ohne gewaehlten Zielordner kann nichts eingelesen werden: erklaeren und zur Ordnerwahl. */
  private void askRootFolder() {
    new AlertDialog.Builder(this)
        .setTitle("Erst Zielordner wählen")
        .setMessage(
            "PaperOtter legt noch im Standardordner „"
                + settings.rootFolderName()
                + "“ ab. Zum Einlesen deiner Ordnerstruktur wähle zuerst den Ordner in Google"
                + " Drive, in dem sie liegt (z. B. „Dokumente“), und tippe dort auf „Diesen Ordner"
                + " wählen“.\n\nDanach hier noch einmal auf „Einlesen“ tippen.")
        .setPositiveButton(
            "Ordner wählen",
            (d, w) -> startActivity(new android.content.Intent(this, FolderPickerActivity.class)))
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  /** Baum aus der Liste aller Drive-Ordner bauen (nach Namen sortiert, wie in Drive). */
  private static void readDriveTree(
      Map<String, List<DriveApi.Item>> children,
      String parentId,
      List<StructureImport.Folder> out,
      int depth,
      int max,
      int[] budget,
      Set<String> seen) {
    List<DriveApi.Item> list = children.get(parentId);
    if (list == null || !seen.add(parentId)) return;
    list.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
    for (DriveApi.Item f : list) {
      if (StructureImport.skip(f.name) || budget[0] <= 0) continue;
      budget[0]--;
      StructureImport.Folder node = new StructureImport.Folder(f.name);
      out.add(node);
      if (depth < max) readDriveTree(children, f.id, node.children, depth + 1, max, budget, seen);
    }
  }

  private static void readNas(
      Nas nas, String rel, List<StructureImport.Folder> out, int depth, int max, int[] budget)
      throws Exception {
    List<Nas.Entry> entries = nas.list(rel);
    entries.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
    for (Nas.Entry e : entries) {
      if (!e.dir || StructureImport.skip(e.name) || budget[0] <= 0) continue;
      budget[0]--;
      StructureImport.Folder node = new StructureImport.Folder(e.name);
      out.add(node);
      if (depth < max) readNas(nas, rel.isEmpty() ? e.name : rel + "/" + e.name, node.children, depth + 1, max, budget);
    }
  }

  private void applyImport(List<StructureImport.Folder> top, boolean replace) {
    if (top.isEmpty()) {
      Ui.toast(this, "Keine Ordner gefunden.");
      return;
    }
    if (replace) {
      StructureImport.replace(work, top);
      changed = true;
      expanded.clear();
      tab = TAB_FOLDERS;
      refresh();
      Ui.toast(this, work.categories.size() + " Ordner übernommen. Prüfen und „Speichern“.");
    } else {
      int n = StructureImport.merge(work, top);
      changed = changed || n > 0;
      tab = TAB_FOLDERS;
      refresh();
      Ui.toast(this, n == 0 ? "Keine neuen Ordner." : n + " neue Ordner ergänzt. Prüfen und „Speichern“.");
    }
  }

  private void moreMenu() {
    String[] items = {
      "Vorlage „Privathaushalt“ laden",
      "Ablage-Profil exportieren (Datei)",
      "Ablage-Profil importieren (Datei)",
      "„Immer so ablegen?“ wieder für alle fragen"
    };
    new AlertDialog.Builder(this)
        .setTitle("Mehr")
        .setItems(
            items,
            (d, w) -> {
              switch (w) {
                case 0:
                  confirmTemplate();
                  break;
                case 1:
                  try {
                    work.validate();
                    exportLauncher.launch("PaperOtter-Ablageprofil.json");
                  } catch (ArchiveConfig.InvalidException e) {
                    Ui.toast(this, "Nicht exportiert: " + e.getMessage());
                  }
                  break;
                case 2:
                  importLauncher.launch(new String[] {"application/json", "text/plain", "*/*"});
                  break;
                default:
                  settings.setAskRules(true);
                  settings.clearDeclinedRules();
                  Ui.toast(this, "Die App fragt wieder bei jedem neuen Absender.");
              }
            })
        .show();
  }

  private void confirmTemplate() {
    new AlertDialog.Builder(this)
        .setTitle("Vorlage laden?")
        .setMessage(
            "Die Ordner werden durch die Vorlage „Privathaushalt (nummeriert)“ ersetzt: 00 Eingang"
                + " bis 12 Sonstiges mit Unterordnern, z. B. 07 Arbeit › Lohnabrechnungen (pro Jahr)."
                + " Gleich benannte Ordner behalten ihre Zuordnung. Wirksam nach „Speichern“.")
        .setPositiveButton(
            "Laden",
            (d, w) -> {
              StructureImport.replace(work, StructureImport.householdTemplate());
              if (work.nameScheme.isEmpty()) work.nameScheme = StructureImport.TEMPLATE_SCHEME;
              expanded.clear();
              tab = TAB_FOLDERS;
              markChanged();
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void writeExport(Uri uri) {
    if (uri == null) return;
    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
      if (out == null) throw new IllegalStateException("Datei nicht beschreibbar");
      out.write(work.toJson().getBytes(StandardCharsets.UTF_8));
      Ui.toast(this, "Ablage-Profil exportiert");
    } catch (Exception e) {
      Ui.toast(this, "Export fehlgeschlagen: " + e.getMessage());
    }
  }

  private void readImport(Uri uri) {
    if (uri == null) return;
    String text;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      if (in == null) throw new IllegalStateException("Datei nicht lesbar");
      java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
      text = bo.toString("UTF-8");
    } catch (Exception e) {
      Ui.toast(this, "Datei nicht lesbar: " + e.getMessage());
      return;
    }
    ArchiveConfig imported;
    try {
      imported = ArchiveConfig.parse(text);
    } catch (ArchiveConfig.InvalidException e) {
      Ui.toast(this, "Kein gültiges Ablage-Profil: " + e.getMessage());
      return;
    }
    final ArchiveConfig src = imported;
    new AlertDialog.Builder(this)
        .setTitle("Ablage-Profil übernehmen?")
        .setMessage(
            src.categories.size()
                + " Ordner, "
                + src.rules.size()
                + " Regeln, "
                + src.senders.size()
                + " Absender und "
                + src.types.size()
                + " Dokumenttypen ersetzen die bisherigen. Deine Profile (Personen) bleiben."
                + " Wirksam nach „Speichern“.")
        .setPositiveButton(
            "Übernehmen",
            (d, w) -> {
              List<ArchiveConfig.Item> myProfiles = new ArrayList<>();
              for (ArchiveConfig.Item p : work.profiles) myProfiles.add(ArchiveConfig.copyItem(p, ArchiveConfig.KIND_PROFILE));
              src.id = work.id; // bleibt mit dem Speicherort gekoppelt
              src.profiles.clear();
              src.profiles.addAll(myProfiles);
              work = src;
              expanded.clear();
              tab = TAB_FOLDERS;
              markChanged();
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  // ------------------------------------------------------------------ Hilfen

  private SwitchCompat switchRow(LinearLayout parent, String label, boolean value) {
    LinearLayout r = Ui.row(this);
    r.setPadding(0, Ui.dp(this, 8), 0, 0);
    r.addView(Ui.text(this, label, 15), Ui.weight(1));
    SwitchCompat sw = new SwitchCompat(this);
    sw.setChecked(value);
    r.addView(sw);
    parent.addView(r);
    return sw;
  }

  private void showText(String title, String text) {
    TextView t = Ui.text(this, text, 13);
    t.setTextIsSelectable(true);
    int p = Ui.dp(this, 16);
    t.setPadding(p, p, p, p);
    ScrollView sv = new ScrollView(this);
    sv.addView(t);
    new AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("Schließen", null).show();
  }

  private void save() {
    if (importRunning) {
      Ui.toast(this, "Die Ordner werden noch eingelesen – bitte kurz warten, dann Speichern.");
      return;
    }
    try {
      work.validate();
    } catch (ArchiveConfig.InvalidException e) {
      Ui.toast(this, "Nicht gespeichert: " + e.getMessage());
      return;
    }
    settings.saveArchiveEdited(work);
    changed = false;
    AppLog.i(this, "Ablage-Profil gespeichert");
    SettingsActivity.syncArchiveInBackground(this, settings, "Ablage-Profil gespeichert");
    finish();
  }

  private void leave() {
    if (!changed) {
      finish();
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Änderungen verwerfen?")
        .setMessage("Die Änderungen am Ablage-Profil wurden noch nicht gespeichert.")
        .setPositiveButton("Verwerfen", (d, w) -> finish())
        .setNeutralButton("Speichern", (d, w) -> save())
        .setNegativeButton("Zurück", null)
        .show();
  }
}
