package de.papernest.drive;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Liste aller Dokumente auf diesem Handy (Datei docs.json im App-Speicher). */
public final class Store {

  private static final Object LOCK = new Object();

  private Store() {}

  public static File docsDir(Context ctx) {
    File d = new File(ctx.getFilesDir(), "docs");
    if (!d.exists()) d.mkdirs();
    return d;
  }

  private static File indexFile(Context ctx) {
    return new File(ctx.getFilesDir(), "docs.json");
  }

  /** Alle Dokumente, neueste zuerst. */
  public static List<DocRecord> all(Context ctx) {
    synchronized (LOCK) {
      List<DocRecord> out = new ArrayList<>();
      File f = indexFile(ctx);
      if (!f.exists()) return out;
      try {
        String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        JSONArray arr = new JSONArray(json);
        for (int i = 0; i < arr.length(); i++) out.add(DocRecord.fromJson(arr.getJSONObject(i)));
      } catch (Exception e) {
        AppLog.e(ctx, "Dokumentliste konnte nicht gelesen werden", e);
      }
      out.sort((a, b) -> Long.compare(b.created, a.created));
      return out;
    }
  }

  public static DocRecord get(Context ctx, String id) {
    for (DocRecord d : all(ctx)) if (d.id.equals(id)) return d;
    return null;
  }

  /** Speichert ein Dokument (neu oder geaendert). */
  public static void put(Context ctx, DocRecord rec) {
    synchronized (LOCK) {
      List<DocRecord> list = all(ctx);
      boolean replaced = false;
      for (int i = 0; i < list.size(); i++) {
        if (list.get(i).id.equals(rec.id)) {
          list.set(i, rec);
          replaced = true;
          break;
        }
      }
      if (!replaced) list.add(rec);
      write(ctx, list);
    }
  }

  public static void remove(Context ctx, String id) {
    synchronized (LOCK) {
      List<DocRecord> list = all(ctx);
      List<DocRecord> keep = new ArrayList<>();
      for (DocRecord d : list) {
        if (d.id.equals(id)) {
          deleteQuietly(d.localPath);
          deleteQuietly(d.textPath);
        } else {
          keep.add(d);
        }
      }
      write(ctx, keep);
    }
  }

  /** Setzt haengengebliebene Uploads (App wurde beendet) wieder auf "wartet". */
  public static void resetStuckUploads(Context ctx) {
    synchronized (LOCK) {
      List<DocRecord> list = all(ctx);
      boolean changed = false;
      for (DocRecord d : list) {
        if (DocRecord.UPLOADING.equals(d.status)) {
          d.status = DocRecord.WAITING;
          changed = true;
        }
      }
      if (changed) write(ctx, list);
    }
  }

  public static int countPending(Context ctx) {
    int n = 0;
    for (DocRecord d : all(ctx)) if (!d.isUploaded()) n++;
    return n;
  }

  private static void write(Context ctx, List<DocRecord> list) {
    try {
      JSONArray arr = new JSONArray();
      for (DocRecord d : list) arr.put(d.toJson());
      File tmp = new File(ctx.getFilesDir(), "docs.json.tmp");
      try (FileOutputStream out = new FileOutputStream(tmp)) {
        out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
        out.getFD().sync();
      }
      File target = indexFile(ctx);
      if (!tmp.renameTo(target)) {
        Files.copy(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        tmp.delete();
      }
    } catch (Exception e) {
      AppLog.e(ctx, "Dokumentliste konnte nicht gespeichert werden", e);
    }
  }

  static void deleteQuietly(String path) {
    if (path == null || path.isEmpty()) return;
    File f = new File(path);
    if (f.exists()) f.delete();
  }

  /** Text einer Datei lesen (leer bei Fehler). */
  public static String readText(String path) {
    if (path == null || path.isEmpty()) return "";
    try {
      return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    } catch (Exception e) {
      return "";
    }
  }

  public static void writeText(File f, String text) throws Exception {
    try (FileOutputStream out = new FileOutputStream(f)) {
      out.write(text.getBytes(StandardCharsets.UTF_8));
    }
  }

  /** Hilfsfunktion fuer JSON-Objekte in den Einstellungen. */
  static JSONObject parseObject(String s) {
    try {
      return new JSONObject(s == null || s.isEmpty() ? "{}" : s);
    } catch (Exception e) {
      return new JSONObject();
    }
  }
}
