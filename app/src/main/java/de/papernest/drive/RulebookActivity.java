package de.papernest.drive;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Standardregelwerk ansehen und anpassen: alle Dokumentarten mit dem Ordner, in den sie gelegt
 * werden. Antippen: anderen Ordner oder Typ waehlen, zuruecksetzen oder ausschalten. Gespeichert wird
 * sofort (Regeln.json, gilt nach dem Abgleich auf allen Handys).
 */
public class RulebookActivity extends AppCompatActivity {

  private static final String[] TOPIC_NAMES = {
    "Allgemein (Ordner richtet sich nach dem Absender)", "Persönliches", "Wohnen", "Auto", "Finanzen",
    "Versicherungen", "Gesundheit", "Arbeit", "Schule und Studium", "Einkäufe", "Behörden und Steuern",
    "Freizeit und Reisen"
  };

  private Settings settings;
  private LinearLayout list;
  private EditText search;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setTitle("Standardregelwerk");
    settings = new Settings(this);
    LinearLayout root = Ui.column(this, 16);
    TextView info =
        Ui.text(
            this,
            Rulebook.kinds().size()
                + " Dokumentarten und "
                + Rulebook.senders().size()
                + " bekannte Absender. Unter jeder Art steht der Ordner, den die App vorschlägt."
                + " Antippen zum Ändern. Legst du ein Dokument beim Prüfen woanders ab, merkt sich die"
                + " App das von selbst.",
            13);
    info.setTextColor(Ui.secondaryText(this));
    root.addView(info);
    search = Ui.edit(this, "", "Suchen, z. B. Strom oder Lohn");
    search.setSingleLine(true);
    search.addTextChangedListener(Ui.onChange(this::refresh));
    root.addView(search);
    list = Ui.column(this, 0);
    root.addView(list);
    ScrollView sv = new ScrollView(this);
    sv.addView(root);
    setContentView(sv);
    refresh();
  }

  private void refresh() {
    list.removeAllViews();
    String q = FilingRules.fold(search.getText().toString());
    ArchiveConfig config = settings.archive();
    SenderRules rules = settings.rules();
    Map<Integer, List<Rulebook.Kind>> groups = new LinkedHashMap<>();
    int[] order = {2, 5, 4, 3, 7, 10, 6, 9, 8, 1, 11, 0};
    for (int t : order) groups.put(t, new ArrayList<>());
    for (Rulebook.Kind k : Rulebook.kinds()) groups.get(Math.max(0, k.topic)).add(k);
    int shown = 0;
    for (Map.Entry<Integer, List<Rulebook.Kind>> g : groups.entrySet()) {
      boolean first = true;
      for (Rulebook.Kind k : g.getValue()) {
        SenderRules.Rule own = rules.findKind(SenderRules.ANY, k.name);
        ArchiveConfig.Item folder = Filing.target(config, rules, k);
        String path = folder == null ? "" : config.displayPath(folder);
        if (!q.isEmpty() && !FilingRules.fold(k.name + " " + path).contains(q)) continue;
        if (first) list.addView(Ui.title(this, TOPIC_NAMES[g.getKey()]));
        first = false;
        list.addView(row(k, own, path), Ui.margins(this, 4, 4));
        shown++;
      }
    }
    if (shown == 0) list.addView(Ui.text(this, "Nichts gefunden.", 14));
  }

  private LinearLayout row(Rulebook.Kind k, SenderRules.Rule own, String path) {
    LinearLayout card = Ui.card(this, Ui.cardBackground(this));
    boolean off = own != null && own.off;
    TextView name = Ui.text(this, k.name, 15);
    name.setTypeface(Typeface.DEFAULT_BOLD);
    card.addView(name);
    String second;
    if (off) {
      second = "ausgeschaltet";
    } else {
      second = path.isEmpty() ? "Ordner je nach Absender" : "📁 " + path;
      if (own != null && own.fixed) second += "  · von dir gewählt";
      else if (own != null && own.count > 0) second += "  · gelernt";
    }
    TextView where = Ui.text(this, second, 13);
    where.setTextColor(off ? Ui.warning(this) : Ui.secondaryText(this));
    card.addView(where);
    card.setOnClickListener(v -> edit(k));
    return card;
  }

  private void edit(Rulebook.Kind k) {
    SenderRules.Rule own = settings.rules().findKind(SenderRules.ANY, k.name);
    boolean off = own != null && own.off;
    List<String> labels = new ArrayList<>();
    List<Runnable> actions = new ArrayList<>();
    if (!off) {
      labels.add("Ordner wählen …");
      actions.add(() -> pickFolder(k));
      labels.add("Dokumenttyp wählen …");
      actions.add(() -> pickType(k));
    }
    if (own != null && !own.categoryId.isEmpty()) {
      labels.add("Zurücksetzen (Vorschlag der App)");
      actions.add(() -> change(r -> r.setKindFolder(k.name, "", "", now())));
    }
    labels.add(off ? "Wieder einschalten" : "Ausschalten (nie als „" + k.name + "“ erkennen)");
    actions.add(() -> change(r -> r.setKindOff(k.name, !off, now())));
    new AlertDialog.Builder(this)
        .setTitle(k.name)
        .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private void pickFolder(Rulebook.Kind k) {
    ArchiveConfig config = settings.archive();
    List<ArchiveConfig.Item> items = config.selectableCategories(null);
    LinearLayout box = Ui.column(this, 16);
    EditText filter = Ui.edit(this, "", "Ordner suchen");
    filter.setSingleLine(true);
    box.addView(filter);
    ListView lv = new ListView(this);
    box.addView(lv, new LinearLayout.LayoutParams(-1, Ui.dp(this, 420)));
    List<ArchiveConfig.Item> shown = new ArrayList<>();
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
    lv.setAdapter(adapter);
    Runnable fill =
        () -> {
          String q = FilingRules.fold(filter.getText().toString());
          adapter.clear();
          shown.clear();
          for (ArchiveConfig.Item it : items) {
            String path = config.displayPath(it);
            if (!q.isEmpty() && !FilingRules.fold(path).contains(q)) continue;
            shown.add(it);
            adapter.add(path);
          }
        };
    filter.addTextChangedListener(Ui.onChange(fill));
    fill.run();
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(k.name + " ablegen in")
            .setView(box)
            .setNegativeButton("Abbrechen", null)
            .create();
    lv.setOnItemClickListener(
        (parent, view, position, id) -> {
          SenderRules.Rule own = settings.rules().findKind(SenderRules.ANY, k.name);
          String type = own == null ? "" : own.typeId;
          change(r -> r.setKindFolder(k.name, shown.get(position).id, type, now()));
          dialog.dismiss();
        });
    dialog.show();
  }

  private void pickType(Rulebook.Kind k) {
    ArchiveConfig config = settings.archive();
    List<ArchiveConfig.Item> types = ArchiveConfig.visible(config.types, null);
    Map<Integer, String> ids = new HashMap<>();
    String[] names = new String[types.size()];
    for (int i = 0; i < names.length; i++) {
      names[i] = types.get(i).name;
      ids.put(i, types.get(i).id);
    }
    new AlertDialog.Builder(this)
        .setTitle("Typ für " + k.name)
        .setItems(
            names,
            (d, which) -> {
              ArchiveConfig.Item folder = Filing.target(config, settings.rules(), k);
              if (folder == null) {
                Ui.toast(this, "Bitte zuerst einen Ordner wählen.");
                return;
              }
              change(r -> r.setKindFolder(k.name, folder.id, ids.get(which), now()));
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  private interface Change {
    void apply(SenderRules rules);
  }

  private void change(Change c) {
    SenderRules rules = settings.rules();
    c.apply(rules);
    settings.saveRules(rules, true);
    refresh();
  }

  private static String now() {
    return Instant.now().toString();
  }
}
