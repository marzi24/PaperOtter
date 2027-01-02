package de.papernest.drive;

import android.content.Context;
import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/**
 * Das Archiv auf dem NAS, aufgebaut wie bei PaperNest 0.2.1:
 *
 * <pre>
 * Freigabe[/Unterordner]/
 *   .papernest/Konfiguration/Archiv.json
 *   .papernest/Metadaten/&lt;Dokument-UUID&gt;.json
 *   [&lt;Profil&gt;/]&lt;Ordner&gt;[/&lt;Unterordner&gt;...][/&lt;Kurs&gt;][/&lt;Person&gt;][/&lt;Jahr&gt;]/&lt;Datei&gt;.pdf
 * </pre>
 *
 * Auf dem NAS gibt es keine unsichtbaren Markierungen wie in Drive; Ordner werden ueber den Namen
 * gefunden. Wird ein Name in der Archiv.json geaendert, benennt die App den Ordner beim naechsten
 * Upload um (die App merkt sich den letzten Namen je UUID).
 */
public final class NasArchive implements AutoCloseable {

  static final String CFG = ".papernest/Konfiguration/";
  static final String META = ".papernest/Metadaten/";

  private final Context ctx;
  private final Settings s;
  private final Nas nas;
  private ArchiveConfig config;

  public NasArchive(Context ctx, Settings s) throws java.io.IOException {
    this.ctx = ctx;
    this.s = s;
    this.nas = new Nas(s);
  }

  public Nas nas() {
    return nas;
  }

  public ArchiveConfig config() {
    return config;
  }

  /** Verbindung pruefen, .papernest-Ordner sicherstellen, Archiv.json und Regeln abgleichen. */
  public void open() throws Exception {
    nas.test();
    nas.mkdirs(CFG);
    nas.mkdirs(META);
    nas.mkdirs(".papernest/Protokolle/");
    ConfigSync.Files files = files();
    config = ConfigSync.syncConfig(ctx, s, Settings.NAS, files);
    try {
      ConfigSync.syncRules(s, files);
    } catch (Exception e) {
      AppLog.e(ctx, "Regeln.json auf dem NAS konnte nicht abgeglichen werden", e);
    }
  }

  private ConfigSync.Files files() {
    return new ConfigSync.Files() {
      @Override
      public String read(String name) throws Exception {
        return nas.readText(CFG + name);
      }

      @Override
      public void write(String name, String content) throws Exception {
        nas.writeText(CFG + name, content);
      }
    };
  }

  /** Archiv.json auf dem NAS durch die lokale ersetzen (alte wird gesichert). */
  public void replaceConfig() throws Exception {
    nas.test();
    nas.mkdirs(CFG);
    ConfigSync.replaceRemote(ctx, s, Settings.NAS, files());
  }

  /** Frist/Stand/Steuer eines schon abgelegten Dokuments in seiner Metadaten-Datei nachziehen. */
  public void patchMetadata(DocRecord d) throws Exception {
    String rel = META + d.id + ".json";
    String text = nas.readText(rel);
    if (text == null) return;
    JSONObject o = Store.parseObject(text);
    d.putStateFields(o);
    nas.writeText(rel, o.toString(2));
  }

  /** Dokument ablegen und Metadaten schreiben. Setzt d.nasPath. */
  public void upload(DocRecord d, File pdf) throws Exception {
    if (config == null) open();
    String folder = targetFolder(d);

    // Schon abgelegt (Verbindung brach nach dem Kopieren ab)? Dann nicht doppelt.
    String metaRel = META + d.id + ".json";
    String name = null;
    String oldMeta = nas.readText(metaRel);
    if (oldMeta != null) {
      JSONObject o = Store.parseObject(oldMeta);
      String rel = o.optString("folder") + "/" + o.optString("file");
      if (!o.optString("file").isEmpty() && nas.exists(rel)) {
        folder = o.optString("folder");
        name = o.optString("file");
        AppLog.i(ctx, "Bereits auf dem NAS, keine zweite Kopie: " + rel);
      }
    }
    if (name == null) {
      name = d.fileName;
      String base = name.replaceFirst("(?i)\\.pdf$", "");
      for (int n = 2; nas.exists(folder + "/" + name) && n < 100; n++) {
        name = base + " (" + n + ").pdf";
      }
      nas.upload(pdf, folder + "/" + name);
    }
    d.nasPath = folder + "/" + name;
    if (!s.useDrive()) {
      d.fileName = name;
      d.driveFolderPath = folder.replace("/", " / ");
    }

    writeMetadata(d, folder, name);
  }

  /** Schon abgelegtes Dokument nach geaenderten Angaben verschieben/umbenennen, Metadaten neu. */
  public void relocate(DocRecord d) throws Exception {
    if (config == null) open();
    if (d.nasPath.isEmpty()) return;
    String folder = targetFolder(d);
    String name = d.fileName;
    String target = folder + "/" + name;
    if (!target.equals(d.nasPath)) {
      if (!nas.exists(d.nasPath)) {
        throw new IllegalStateException("Datei auf dem NAS nicht gefunden: " + d.nasPath);
      }
      String base = name.replaceFirst("(?i)\\.pdf$", "");
      for (int n = 2; nas.exists(folder + "/" + name) && n < 100; n++) {
        name = base + " (" + n + ").pdf";
      }
      target = folder + "/" + name;
      nas.rename(d.nasPath, target, false);
      AppLog.i(ctx, "Auf dem NAS neu abgelegt: " + target);
    }
    d.nasPath = target;
    if (!s.useDrive()) {
      d.fileName = name;
      d.driveFolderPath = folder.replace("/", " / ");
    }
    writeMetadata(d, folder, name);
  }

  /** Metadaten wie im Original; vorhandene Felder, die hier fehlen, bleiben erhalten. */
  private void writeMetadata(DocRecord d, String folder, String name) {
    String metaRel = META + d.id + ".json";
    try {
      JSONObject meta = d.toArchiveMetadata(folder, Instant.now().toString(), "");
      meta.put("file", name);
      if (d.driveFileId.isEmpty()) {
        meta.remove("driveFileId");
        meta.remove("driveFolderId");
      }
      String old = nas.readText(metaRel);
      if (old != null) DriveArchive.mergeMetadata(Store.parseObject(old), meta);
      nas.writeText(metaRel, meta.toString(2));
    } catch (Exception e) {
      AppLog.e(ctx, "Metadaten auf dem NAS nicht gespeichert: " + name, e);
    }
  }

  /** Zielordner (relativ zur Freigabe) ermitteln und anlegen. */
  private String targetFolder(DocRecord d) throws Exception {
    ArchiveConfig.Item profile = resolve(config.profiles, d.profileId, d.profile);
    ArchiveConfig.Item category = resolve(config.categories, d.categoryId, d.category);
    ArchiveConfig.Item type = resolve(config.types, d.typeId, d.docType);
    d.profileId = profile.id;
    d.profile = profile.name;
    d.categoryId = category.id;
    d.category = category.name;
    d.typeId = type.id;
    d.docType = type.name;

    // Aus Drive aufgenommen und am bisherigen Ort gelassen: gleicher Pfad auf dem NAS
    if (!d.keepFolderPath.isEmpty()) {
      List<String> keep = new ArrayList<>();
      for (String p : d.keepFolderPath.split(" / ")) {
        String c = ArchiveConfig.clean(p);
        if (!c.isEmpty()) keep.add(c);
      }
      if (!keep.isEmpty()) {
        String folder = join(keep);
        nas.mkdirs(folder);
        return folder;
      }
    }

    List<String> path = new ArrayList<>();
    if (s.profileFolders()) path.add(folderName("", profile));
    for (ArchiveConfig.Item c : config.chain(category)) path.add(folderName(join(path), c));
    String course = ArchiveConfig.clean(d.course);
    if (category.course && !course.isEmpty()) path.add(course);
    path.addAll(DriveArchive.autoSubfolders(s, config, category, profile, d));
    String folder = join(path);
    nas.mkdirs(folder);
    return folder;
  }

  /**
   * Ordnername fuer einen Archiv-Eintrag. Wurde der Eintrag umbenannt und gibt es den alten Ordner
   * noch (und den neuen nicht), wird der alte Ordner umbenannt.
   */
  private String folderName(String parent, ArchiveConfig.Item item) throws Exception {
    String name = item.name;
    String last = s.nasFolderName(item.id);
    String pre = parent.isEmpty() ? "" : parent + "/";
    if (!last.isEmpty() && !last.equals(name)) {
      if (nas.isDir(pre + last) && !nas.isDir(pre + name)) {
        nas.rename(pre + last, pre + name, true);
        AppLog.i(ctx, "NAS-Ordner umbenannt: " + last + " → " + name);
      }
    }
    if (!last.equals(name)) s.setNasFolderName(item.id, name);
    return name;
  }

  private static String join(List<String> parts) {
    return String.join("/", parts);
  }

  private static ArchiveConfig.Item resolve(List<ArchiveConfig.Item> list, String id, String name) {
    ArchiveConfig.Item it = ArchiveConfig.byId(list, id);
    if (it == null) it = ArchiveConfig.byName(list, name);
    if (it == null) {
      it = ArchiveConfig.byName(list, ArchiveConfig.HOUSEHOLD);
      if (it == null) it = list.get(0);
    }
    return it;
  }

  @Override
  public void close() {
    nas.close();
  }
}
