package de.papernest.drive;

import android.content.Context;
import java.io.File;

/** Raeumt lokale PDF-Kopien auf, die sicher in Drive liegen (Einstellung "Automatisch löschen"). */
public final class Cleanup {

  private Cleanup() {}

  public static void run(Context ctx) {
    try {
      Settings s = new Settings(ctx);
      int days = s.cleanupDays();
      if (days <= 0) return;
      long limit = System.currentTimeMillis() - days * 24L * 3600 * 1000;
      int removed = 0;
      for (DocRecord d : Store.all(ctx)) {
        if (!d.isUploaded() || d.localDeleted || d.uploadedAt == 0 || d.uploadedAt > limit) continue;
        File f = new File(d.localPath);
        if (f.exists() && f.delete()) removed++;
        d.localDeleted = true;
        Store.put(ctx, d);
      }
      if (removed > 0) AppLog.i(ctx, "Aufgeräumt: " + removed + " lokale PDF(s) älter als " + days + " Tage");
    } catch (Exception e) {
      AppLog.e(ctx, "Aufräumen fehlgeschlagen", e);
    }
  }
}
