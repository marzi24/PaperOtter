package de.papernest.drive;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;

/**
 * Prueft, ob abgelegte Dokumente in Google Drive noch da sind. Wird eine Datei in Drive geloescht
 * oder in den Papierkorb verschoben, merkt die App das sonst nicht und zeigt weiter "In Google
 * Drive" an. Laeuft hoechstens alle 10 Minuten (Startseite) oder auf Wunsch sofort.
 */
final class DriveCheck {

  private static final String PREFS = "drive-check";
  private static final long INTERVAL = 10 * 60_000L;
  /** Mehr Dokumente pruefen wir in einem Durchgang nicht (eine Anfrage je Dokument). */
  private static final int MAX = 300;

  private DriveCheck() {}

  /** Ist wieder eine Pruefung faellig? */
  static boolean due(Context ctx) {
    return System.currentTimeMillis() - prefs(ctx).getLong("last", 0) >= INTERVAL;
  }

  /** Naechste Pruefung sofort erlauben (z. B. nach Wiederherstellen). */
  static void invalidate(Context ctx) {
    prefs(ctx).edit().putLong("last", 0).apply();
  }

  /**
   * Alle abgelegten Dokumente mit Drive-ID pruefen und den Zustand merken.
   *
   * @return Anzahl der Dokumente, deren Zustand sich geaendert hat
   */
  static int run(Context ctx, DriveApi api) throws IOException {
    int changed = 0;
    int n = 0;
    for (DocRecord d : Store.all(ctx)) {
      if (!d.isUploaded() || d.driveFileId.isEmpty()) continue;
      if (n++ >= MAX) break;
      String st = api.fileState(d.driveFileId);
      if (st.equals(d.driveMissing)) continue;
      DocRecord fresh = Store.get(ctx, d.id);
      if (fresh == null || !fresh.isUploaded() || !d.driveFileId.equals(fresh.driveFileId)) continue;
      fresh.driveMissing = st;
      Store.put(ctx, fresh);
      changed++;
      AppLog.i(
          ctx,
          (DriveApi.STATE_OK.equals(st)
                  ? "Wieder in Drive"
                  : DriveApi.STATE_TRASHED.equals(st) ? "Im Drive-Papierkorb" : "In Drive gelöscht")
              + ": " + d.fileName);
    }
    prefs(ctx).edit().putLong("last", System.currentTimeMillis()).apply();
    return changed;
  }

  private static SharedPreferences prefs(Context ctx) {
    return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }
}
