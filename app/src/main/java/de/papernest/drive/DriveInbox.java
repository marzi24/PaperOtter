package de.papernest.drive;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * PDFs im Zielordner in Google Drive, die PaperOtter noch nicht erfasst hat (keine PaperOtter-
 * Kennung). Unterscheidet den Eingangsordner ("00 Eingang") vom Rest ("Nicht erfasst").
 */
final class DriveInbox {

  private DriveInbox() {}

  /** Ein nicht erfasstes PDF. */
  static final class Item {
    final String id;
    final String name;
    final String modified;
    /** Ordnerpfad unterhalb des Zielordners, "" = direkt im Zielordner. */
    final String folderPath;
    /** Drive-ID des Ordners, in dem das PDF liegt. */
    String parentId = "";
    final long size;
    /** Wird gerade aufgenommen (lokal gespeichert, Original noch nicht im Papierkorb). */
    boolean pending;

    Item(String id, String name, String modified, String folderPath, long size) {
      this.id = id;
      this.name = name;
      this.modified = modified;
      this.folderPath = folderPath;
      this.size = size;
    }
  }

  /** Ergebnis einer Suche ueber den ganzen Zielordner. */
  static final class Scan {
    final List<Item> inbox = new ArrayList<>();
    final List<Item> uncaptured = new ArrayList<>();
    String inboxName = "";
  }

  /** "00 Eingang", "Eingang", "Posteingang" oder "Inbox" (Nummern vorne egal). */
  static boolean isInboxName(String name) {
    if (name == null) return false;
    String n = name.toLowerCase(Locale.ROOT).replaceFirst("^[0-9 ._-]+", "").trim();
    return n.equals("eingang") || n.equals("posteingang") || n.equals("inbox");
  }

  /** Drive-IDs der Originale, die gerade aufgenommen werden. */
  static Set<String> pendingSources(Context ctx) {
    Set<String> out = new HashSet<>();
    for (DocRecord d : Store.all(ctx)) if (!d.sourceDriveId.isEmpty()) out.add(d.sourceDriveId);
    return out;
  }

  /** Ganzen Zielordner durchsuchen (zwei Abfragen: alle Ordner, alle PDFs). */
  static Scan scan(Context ctx, DriveApi api, String rootId) throws IOException {
    Scan scan = new Scan();
    Map<String, DriveApi.Item> folders = new HashMap<>();
    for (DriveApi.Item f : api.listAllFolders()) folders.put(f.id, f);
    String inboxId = "";
    for (DriveApi.Item f : folders.values()) {
      if (rootId.equals(f.parent) && isInboxName(f.name)) {
        inboxId = f.id;
        scan.inboxName = f.name;
        break;
      }
    }
    Map<String, String> paths = new HashMap<>();
    Set<String> outside = new HashSet<>();
    Set<String> pending = pendingSources(ctx);
    for (DriveApi.Item p : api.listAllPdfs()) {
      if (p.props.containsKey(DriveArchive.KEY_ID)) continue; // von PaperOtter abgelegt
      String path = pathOf(p.parent, rootId, folders, paths, outside, 0);
      if (path == null) continue; // nicht im Zielordner (oder in .papernest)
      Item it = new Item(p.id, p.name, p.modified, path, p.size);
      it.parentId = p.parent;
      it.pending = pending.contains(p.id);
      boolean inInbox = !inboxId.isEmpty() && isUnder(p.parent, inboxId, rootId, folders);
      (inInbox ? scan.inbox : scan.uncaptured).add(it);
    }
    sort(scan.inbox);
    sort(scan.uncaptured);
    return scan;
  }

  /** Nur den Eingangsordner pruefen (schnell, fuer die Startseite). -1 = kein Eingangsordner. */
  static int countInbox(Context ctx, DriveApi api, String rootId) throws IOException {
    String inboxId = null;
    for (DriveApi.Folder f : api.listFolders(rootId)) {
      if (isInboxName(f.name)) {
        inboxId = f.id;
        break;
      }
    }
    if (inboxId == null) return -1;
    Set<String> pending = pendingSources(ctx);
    int n = 0;
    for (DriveApi.Item p : api.listPdfs(inboxId)) {
      if (!p.props.containsKey(DriveArchive.KEY_ID) && !pending.contains(p.id)) n++;
    }
    return n;
  }

  private static void sort(List<Item> list) {
    list.sort(
        (a, b) -> {
          int c = a.folderPath.compareToIgnoreCase(b.folderPath);
          return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
        });
  }

  /** Pfad eines Ordners unterhalb des Zielordners; null = liegt nicht darunter. */
  private static String pathOf(
      String folderId,
      String rootId,
      Map<String, DriveApi.Item> folders,
      Map<String, String> cache,
      Set<String> outside,
      int depth) {
    if (folderId == null || folderId.isEmpty()) return null;
    if (folderId.equals(rootId)) return "";
    if (cache.containsKey(folderId)) return cache.get(folderId);
    if (outside.contains(folderId) || depth > 40) return null;
    DriveApi.Item f = folders.get(folderId);
    String result = null;
    if (f != null && !f.name.startsWith(".")) {
      String parent = pathOf(f.parent, rootId, folders, cache, outside, depth + 1);
      if (parent != null) result = parent.isEmpty() ? f.name : parent + " / " + f.name;
    }
    if (result == null) outside.add(folderId);
    else cache.put(folderId, result);
    return result;
  }

  private static boolean isUnder(
      String folderId, String ancestorId, String rootId, Map<String, DriveApi.Item> folders) {
    String id = folderId;
    for (int i = 0; i < 40 && id != null && !id.isEmpty() && !id.equals(rootId); i++) {
      if (id.equals(ancestorId)) return true;
      DriveApi.Item f = folders.get(id);
      id = f != null ? f.parent : null;
    }
    return false;
  }

  /** PDF aus Drive in einen Ordner laden (Dateiname aus dem Drive-Namen). */
  static File download(DriveApi api, String id, String name, File dir) throws IOException {
    dir.mkdirs();
    String safe = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", "_").trim();
    if (safe.isEmpty()) safe = id;
    if (!safe.toLowerCase(Locale.ROOT).endsWith(".pdf")) safe += ".pdf";
    File dest = new File(dir, safe);
    api.downloadFile(id, dest);
    return dest;
  }

  // ---------------------------------------------------------------- Merker fuer die Startseite

  private static SharedPreferences prefs(Context ctx) {
    return ctx.getSharedPreferences("inbox", Context.MODE_PRIVATE);
  }

  /** Zuletzt gezaehlte neue PDFs im Eingang (-1 = unbekannt/kein Eingang). */
  static int lastCount(Context ctx) {
    return prefs(ctx).getInt("count", -1);
  }

  static long lastCheck(Context ctx) {
    return prefs(ctx).getLong("checked", 0);
  }

  static void remember(Context ctx, int count) {
    prefs(ctx).edit().putInt("count", count).putLong("checked", System.currentTimeMillis()).apply();
  }

  /** Nach einer Aufnahme neu zaehlen lassen. */
  static void invalidate(Context ctx) {
    prefs(ctx).edit().putLong("checked", 0).apply();
  }
}
