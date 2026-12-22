package de.papernest.drive;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Einfaches Geraeteprotokoll (Datei log.txt im App-Speicher, max. ca. 200 KB). */
public final class AppLog {

  private static final String TAG = "PaperOtter";
  private static final long MAX_SIZE = 200 * 1024;

  private AppLog() {}

  private static File file(Context ctx) {
    return new File(ctx.getFilesDir(), "log.txt");
  }

  public static void i(Context ctx, String msg) {
    Log.i(TAG, msg);
    write(ctx, "INFO ", msg);
  }

  public static void e(Context ctx, String msg, Throwable t) {
    Log.e(TAG, msg, t);
    write(ctx, "FEHLER", msg + (t != null ? ": " + t.getClass().getSimpleName() + " " + t.getMessage() : ""));
  }

  private static synchronized void write(Context ctx, String level, String msg) {
    if (ctx == null) return;
    try {
      File f = file(ctx);
      if (f.length() > MAX_SIZE) {
        File old = new File(ctx.getFilesDir(), "log.old.txt");
        old.delete();
        f.renameTo(old);
      }
      String ts = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(new Date());
      try (FileWriter w = new FileWriter(f, true)) {
        w.write(ts + "  " + level + "  " + msg + "\n");
      }
    } catch (Exception ignored) {
      // Protokoll darf nie die App stoeren
    }
  }

  /** Absturz sofort und vollstaendig schreiben (die App wird gleich beendet). */
  public static void crash(Context ctx, String msg) {
    Log.e(TAG, msg);
    write(ctx, "ABSTURZ", msg);
  }

  /** Protokoll als Datei zum Teilen (inkl. vorheriger Datei). */
  public static File exportFile(Context ctx) throws Exception {
    File dir = new File(ctx.getCacheDir(), "share");
    dir.mkdirs();
    File out = new File(dir, "PaperOtter-Protokoll.txt");
    String old = Store.readText(new File(ctx.getFilesDir(), "log.old.txt").getAbsolutePath());
    String cur = Store.readText(file(ctx).getAbsolutePath());
    Store.writeText(out, old + cur);
    return out;
  }

  public static String read(Context ctx) {
    String s = Store.readText(file(ctx).getAbsolutePath());
    return s.isEmpty() ? "(Protokoll ist leer)" : s;
  }

  public static void clear(Context ctx) {
    file(ctx).delete();
    new File(ctx.getFilesDir(), "log.old.txt").delete();
  }
}
