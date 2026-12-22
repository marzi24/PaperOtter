package de.papernest.drive;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Zielordner in Google Drive auswaehlen (durch Ordner navigieren, neuen Ordner anlegen). */
public class FolderPickerActivity extends AppCompatActivity {

  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final List<DriveApi.Folder> path = new ArrayList<>(); // Navigationspfad
  private String token;

  private TextView pathView;
  private TextView status;
  private LinearLayout list;
  private MaterialButton chooseButton;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setTitle("Zielordner wählen");
    path.add(new DriveApi.Folder("root", "Meine Ablage"));

    LinearLayout col = Ui.column(this, 16);
    pathView = Ui.text(this, "", 15);
    col.addView(pathView);
    status = Ui.text(this, "Ordner werden geladen…", 13);
    status.setTextColor(Ui.secondaryText(this));
    col.addView(status);

    LinearLayout buttons = Ui.row(this);
    chooseButton = Ui.button(this, "Diesen Ordner wählen", v -> choose());
    MaterialButton newFolder =
        Ui.outlineButton(
            this,
            "Neuer Ordner",
            v -> {
              if (DriveApi.SHARED.equals(current().id)) {
                Ui.toast(this, "Erst einen freigegebenen Ordner öffnen.");
              } else {
                askNewFolder();
              }
            });
    buttons.addView(chooseButton, Ui.weight(1.4f));
    LinearLayout.LayoutParams lp = Ui.weight(1);
    lp.leftMargin = Ui.dp(this, 8);
    buttons.addView(newFolder, lp);
    col.addView(buttons, Ui.margins(this, 8, 8));

    ScrollView sv = new ScrollView(this);
    list = Ui.column(this, 0);
    sv.addView(list);
    col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
    setContentView(col);

    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                if (path.size() > 1) {
                  path.remove(path.size() - 1);
                  load();
                } else {
                  finish();
                }
              }
            });

    io.execute(
        () -> {
          try {
            token = DriveAuth.tokenBlocking(this);
            runOnUiThread(this::load);
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  Ui.toast(this, "Bitte zuerst in den Einstellungen mit Google Drive verbinden.");
                  finish();
                });
          }
        });
  }

  private DriveApi.Folder current() {
    return path.get(path.size() - 1);
  }

  private String pathText() {
    StringBuilder sb = new StringBuilder();
    // Freigegebene Ordner liegen nicht in "Meine Ablage": Pfad ab "Für mich freigegeben"
    int start = path.size() > 1 && DriveApi.SHARED.equals(path.get(1).id) ? 1 : 0;
    for (int i = start; i < path.size(); i++) {
      if (i > start) sb.append(" / ");
      sb.append(path.get(i).name);
    }
    return sb.toString();
  }

  private void load() {
    pathView.setText(pathText());
    status.setText("Ordner werden geladen…");
    list.removeAllViews();
    Ui.enable(chooseButton, false);
    String parent = current().id;
    io.execute(
        () -> {
          try {
            List<DriveApi.Folder> folders = new DriveApi(token).listFolders(parent);
            runOnUiThread(() -> show(folders));
          } catch (Exception e) {
            AppLog.e(this, "Ordner konnten nicht geladen werden", e);
            runOnUiThread(() -> status.setText("Fehler: " + e.getMessage()));
          }
        });
  }

  private void show(List<DriveApi.Folder> folders) {
    status.setText(folders.isEmpty() ? "Keine Unterordner" : folders.size() + " Unterordner");
    // In der Liste "Für mich freigegeben" selbst kann man nichts ablegen, nur darin
    Ui.enable(chooseButton, !DriveApi.SHARED.equals(current().id));
    if (path.size() == 1) {
      TextView shared = Ui.text(this, "👥  Für mich freigegeben", 16);
      shared.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
      shared.setTextColor(Ui.accent(this));
      shared.setBackgroundResource(android.R.drawable.list_selector_background);
      shared.setOnClickListener(
          v -> {
            path.add(new DriveApi.Folder(DriveApi.SHARED, "Für mich freigegeben"));
            load();
          });
      list.addView(shared);
      TextView hint =
          Ui.text(
              this,
              "Hier findest du z. B. den PaperOtter-Ordner, den dein Partner oder deine Partnerin"
                  + " in Drive mit dir geteilt hat. Dann nutzt ihr beide dasselbe Archiv.",
              12);
      hint.setTextColor(Ui.secondaryText(this));
      list.addView(hint);
    }
    if (path.size() > 1) {
      TextView up = Ui.text(this, "⬑  Zurück", 16);
      up.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
      up.setOnClickListener(
          v -> {
            path.remove(path.size() - 1);
            load();
          });
      list.addView(up);
    }
    for (DriveApi.Folder f : folders) {
      TextView t = Ui.text(this, "📁  " + f.name, 16);
      t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
      t.setBackgroundResource(android.R.drawable.list_selector_background);
      t.setOnClickListener(
          v -> {
            path.add(f);
            load();
          });
      list.addView(t);
    }
  }

  private void choose() {
    DriveApi.Folder f = current();
    Settings s = new Settings(this);
    s.setPairedArchiveId(""); // im neuen Zielordner das dortige Archiv uebernehmen
    if ("root".equals(f.id)) {
      // Nicht lose ins Hauptverzeichnis: dann wie Standard den Ordner PaperOtter benutzen
      s.setRootFolder("", "Meine Ablage / PaperOtter");
      Ui.toast(this, "Hauptverzeichnis gewählt: Scans landen im Ordner PaperOtter.");
    } else {
      s.setRootFolder(f.id, pathText());
      Ui.toast(this, "Zielordner: " + pathText());
    }
    UploadWorker.enqueue(this);
    finish();
  }

  private void askNewFolder() {
    EditText name = new EditText(this);
    name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    name.setHint("Ordnername");
    int p = Ui.dp(this, 20);
    LinearLayout wrap = Ui.column(this, 0);
    wrap.setPadding(p, p / 2, p, 0);
    wrap.addView(name);
    new AlertDialog.Builder(this)
        .setTitle("Neuer Ordner in " + current().name)
        .setView(wrap)
        .setPositiveButton(
            "Anlegen",
            (d, w) -> {
              String n = name.getText().toString().trim();
              if (n.isEmpty()) return;
              String parent = current().id;
              io.execute(
                  () -> {
                    try {
                      new DriveApi(token).createFolder(parent, n);
                      runOnUiThread(this::load);
                    } catch (Exception e) {
                      runOnUiThread(() -> Ui.toast(this, "Anlegen fehlgeschlagen: " + e.getMessage()));
                    }
                  });
            })
        .setNegativeButton("Abbrechen", null)
        .show();
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.shutdown();
  }
}
