package de.papernest.drive;

import android.app.Activity;
import android.content.Intent;
import android.view.Menu;
import android.view.View;
import android.widget.LinearLayout;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/**
 * Leiste unten mit den drei Hauptbereichen: Start, Archiv, Einstellungen.
 *
 * <p>Die Startseite bleibt immer unten im Stapel: Archiv und Einstellungen liegen direkt darueber.
 * "Zurueck" fuehrt so immer zur Startseite, und ein Wechsel zwischen Archiv und Einstellungen
 * stapelt nichts auf.
 */
final class NavBar {

  static final int START = 1;
  static final int ARCHIVE = 2;
  static final int SETTINGS = 3;

  private NavBar() {}

  /** Inhalt (fuellt den Platz) mit der Leiste darunter. */
  static View wrap(Activity a, View content, int selected) {
    LinearLayout root = new LinearLayout(a);
    root.setOrientation(LinearLayout.VERTICAL);
    root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
    BottomNavigationView nav = new BottomNavigationView(a);
    Menu m = nav.getMenu();
    m.add(Menu.NONE, START, 0, "Start").setIcon(R.drawable.ic_nav_start);
    m.add(Menu.NONE, ARCHIVE, 1, "Archiv").setIcon(R.drawable.ic_nav_archive);
    m.add(Menu.NONE, SETTINGS, 2, "Einstellungen").setIcon(R.drawable.ic_nav_settings);
    nav.setLabelVisibilityMode(BottomNavigationView.LABEL_VISIBILITY_LABELED);
    nav.setSelectedItemId(selected);
    nav.setOnItemSelectedListener(
        item -> {
          go(a, selected, item.getItemId());
          return false; // Auswahl zeigt die neue Seite selbst
        });
    nav.setElevation(Ui.dp(a, 8));
    root.addView(nav, new LinearLayout.LayoutParams(-1, -2));
    return root;
  }

  static void go(Activity a, int from, int to) {
    if (from == to) return;
    if (to == START) {
      // Startseite liegt darunter; kam man von aussen (z. B. Benachrichtigung), neu oeffnen
      if (a.isTaskRoot()) a.startActivity(new Intent(a, MainActivity.class));
      a.finish();
      a.overridePendingTransition(0, 0);
      return;
    }
    Intent i = new Intent(a, to == ARCHIVE ? ArchiveActivity.class : SettingsActivity.class);
    a.startActivity(i);
    if (from != START) a.finish();
    a.overridePendingTransition(0, 0);
  }
}
