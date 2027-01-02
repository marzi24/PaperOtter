package de.papernest.drive;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Das Archiv in Google Drive, aufgebaut wie bei PaperNest 0.2.1 auf dem NAS:
 *
 * <pre>
 * Zielordner/
 *   .papernest/Konfiguration/Archiv.json   Profile, Kategorien, Typen mit UUIDs
 *   .papernest/Metadaten/&lt;Dokument-UUID&gt;.json
 *   [&lt;Profil&gt;/]&lt;Ordner&gt;[/&lt;Unterordner&gt;...][/&lt;Kurs&gt;][/&lt;Person&gt;][/&lt;Jahr&gt;]/&lt;Datei&gt;.pdf
 * </pre>
 *
 * Profil- und Kategorieordner tragen in Drive die App-Eigenschaft {@code papernestId} mit der UUID
 * aus der Archiv.json. Gefunden werden sie ueber diese UUID, nicht ueber den Namen. Ordner duerfen
 * deshalb in Drive umbenannt oder verschoben werden. Wird ein Name in der Archiv.json geaendert,
 * benennt die App den Ordner beim naechsten Upload passend um.
 */
public final class DriveArchive {

  public static final String KEY_ID = "papernestId";
  public static final String KEY_KIND = "papernestKind";

  private final Context ctx;
  private final Settings s;
  private final DriveApi api;
  private String rootId;
  private String metaDirId;
  private ArchiveConfig config;

  public DriveArchive(Context ctx, Settings s, DriveApi api) {
    this.ctx = ctx;
    this.s = s;
    this.api = api;
  }

  public ArchiveConfig config() {
    return config;
  }

  /**
   * Oeffnet das Archiv: Zielordner und .papernest-Ordner sicherstellen, Archiv.json lesen oder
   * anlegen, Kopplung pruefen. Danach gilt die Archiv.json aus Drive auch lokal.
   */
  public void open() throws Exception {
    rootId = rootFolder();
    String pn = api.findOrCreateFolder(rootId, ".papernest");
    String cfgDir = api.findOrCreateFolder(pn, "Konfiguration");
    metaDirId = api.findOrCreateFolder(pn, "Metadaten");
    api.findOrCreateFolder(pn, "Protokolle");

    ConfigSync.Files files = configFiles(cfgDir);
    config = ConfigSync.syncConfig(ctx, s, Settings.DRIVE, files);
    try {
      ConfigSync.syncRules(s, files);
    } catch (Exception e) {
      // Regeln sind nur Komfort: Uploads laufen trotzdem
      AppLog.e(ctx, "Regeln.json konnte nicht abgeglichen werden", e);
    }
  }

  /** Archiv.json und Regeln.json im Ordner .papernest/Konfiguration in Drive. */
  private ConfigSync.Files configFiles(String cfgDir) {
    return new ConfigSync.Files() {
      @Override
      public String read(String name) throws Exception {
        String id = api.findChild(cfgDir, name, false);
        return id == null ? null : api.downloadText(id);
      }

      @Override
      public void write(String name, String content) throws Exception {
        String id = api.findChild(cfgDir, name, false);
        if (id != null) api.updateText(id, content, "application/json");
        else api.uploadText(name, cfgDir, content, "application/json");
      }
    };
  }

  /** Archiv.json in Drive durch die lokale ersetzen (alte wird gesichert). */
  public void replaceConfig() throws Exception {
    rootId = rootFolder();
    String pn = api.findOrCreateFolder(rootId, ".papernest");
    String cfgDir = api.findOrCreateFolder(pn, "Konfiguration");
    ConfigSync.replaceRemote(ctx, s, Settings.DRIVE, configFiles(cfgDir));
  }

  /**
   * Ordner .papernest/Metadaten zum Lesen (Archiv-Ansicht), ohne Archiv.json abzugleichen.
   * Gibt null zurueck, wenn es ihn noch nicht gibt.
   */
  public String metadataFolderId() throws Exception {
    String root = rootFolder();
    String cached = s.cachedFolderId("@meta-dir:" + root);
    if (!cached.isEmpty()) return cached;
    String pn = api.findChild(root, ".papernest", true);
    if (pn == null) return null;
    String meta = api.findChild(pn, "Metadaten", true);
    if (meta != null) s.cacheFolderId("@meta-dir:" + root, meta);
    return meta;
  }

  /** Frist/Stand/Steuer eines schon abgelegten Dokuments in seiner Metadaten-Datei nachziehen. */
  public void patchMetadata(DocRecord d) throws Exception {
    String metaDir = metadataFolderId();
    if (metaDir == null) return;
    String id = api.findChild(metaDir, d.id + ".json", false);
    if (id == null) return; // keine Metadaten (z. B. sehr alter Upload)
    org.json.JSONObject o = Store.parseObject(api.downloadText(id));
    d.putStateFields(o);
    api.updateText(id, o.toString(2), "application/json");
  }

  /** Laedt ein Dokument in seinen Ordner und legt die Metadaten-Datei an. */
  public void upload(DocRecord d, File pdf) throws Exception {
    if (config == null) open();
    List<String> path = new ArrayList<>();
    String folder = targetFolder(d, path);

    // Schon hochgeladen (z. B. Verbindung brach nach dem Upload ab)? Dann nicht doppelt ablegen.
    DriveApi.Folder existing = api.findByProperty(KEY_ID, d.id, false);
    String name = d.fileName;
    if (existing == null && !d.allowDuplicate) {
      // Genau dieselbe Datei liegt schon im Zielordner (z. B. doppelt aufgenommen)? Dann anhalten
      // und fragen, statt still eine zweite Kopie anzulegen. Das Original aus dem Eingang zaehlt nicht.
      DriveApi.Folder same = api.findSamePdf(folder, md5(pdf), d.sourceDriveId);
      if (same != null) throw new DuplicateException(same.id, same.name);
    }
    if (existing == null) {
      // Gleicher Name schon vorhanden: wie im Original " (2)", " (3)" ... anhaengen
      String base = name.replaceFirst("(?i)\\.pdf$", "");
      for (int n = 2; api.findChild(folder, name, false) != null && n < 100; n++) {
        name = base + " (" + n + ").pdf";
      }
      d.fileName = name;
    } else {
      d.fileName = existing.name;
      AppLog.i(ctx, "Bereits in Drive, kein zweiter Upload: " + existing.name);
    }

    String fileId =
        existing != null ? existing.id : api.uploadPdf(pdf, name, folder, description(d), props(d));
    d.driveFileId = fileId;
    d.driveFolderPath = String.join(" / ", path);
    d.quality = d.quality == 0 ? s.quality() : d.quality;
    writeMetadata(d, path, folder);
  }

  /** Gleiche Datei liegt schon im Zielordner; der Upload wartet auf eine Entscheidung. */
  public static final class DuplicateException extends Exception {
    public final String fileId;
    public final String name;

    DuplicateException(String fileId, String name) {
      super("Gleiche Datei liegt schon in Drive: „" + name + "“");
      this.fileId = fileId;
      this.name = name;
    }
  }

  /** MD5 einer Datei als Hex (wie md5Checksum in Drive); leer bei Fehlern. */
  static String md5(File f) {
    try (java.io.InputStream in = new java.io.FileInputStream(f)) {
      java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
      byte[] buf = new byte[65536];
      int n;
      while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
      StringBuilder sb = new StringBuilder();
      for (byte b : md.digest()) sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
      return sb.toString();
    } catch (Exception e) {
      return "";
    }
  }

  /**
   * Metadaten-Datei eines Dokuments in den Drive-Papierkorb (Eintrag verschwindet aus dem Archiv).
   * Fehlt sie, passiert nichts.
   */
  public void trashMetadata(String docId) throws Exception {
    String metaDir = metadataFolderId();
    if (metaDir == null || docId == null || docId.isEmpty()) return;
    String id = api.findChild(metaDir, docId + ".json", false);
    if (id != null) api.trash(id);
  }

  /**
   * Schon abgelegtes Dokument nach geaenderten Angaben in den richtigen Ordner verschieben,
   * umbenennen und Beschreibung, Eigenschaften und Metadaten neu schreiben.
   */
  public void relocate(DocRecord d) throws Exception {
    if (config == null) open();
    String fileId = d.driveFileId;
    if (fileId.isEmpty()) {
      DriveApi.Folder f = api.findByProperty(KEY_ID, d.id, false);
      if (f == null) throw new IllegalStateException("Datei in Drive nicht gefunden");
      fileId = f.id;
    }
    List<String> path = new ArrayList<>();
    String folder = targetFolder(d, path);
    String name = d.fileName;
    String base = name.replaceFirst("(?i)\\.pdf$", "");
    for (int n = 2; n < 100; n++) {
      String other = api.findChild(folder, name, false);
      if (other == null || other.equals(fileId)) break;
      name = base + " (" + n + ").pdf";
    }
    api.move(fileId, folder);
    api.patch(fileId, name, description(d), props(d));
    d.fileName = name;
    d.driveFileId = fileId;
    d.driveFolderPath = String.join(" / ", path);
    writeMetadata(d, path, folder);
    AppLog.i(ctx, "In Drive neu abgelegt: " + d.driveFolderPath + " / " + name);
  }

  private Map<String, String> props(DocRecord d) {
    Map<String, String> props = new LinkedHashMap<>();
    props.put(KEY_ID, d.id);
    props.put(KEY_KIND, "document");
    props.put("archiveId", config.id);
    props.put("profileId", d.profileId);
    props.put("categoryId", d.categoryId);
    props.put("typeId", d.typeId);
    props.put("datum", d.date);
    return props;
  }

  /**
   * Metadaten wie im Original: .papernest/Metadaten/<UUID>.json. Eine vorhandene Datei wird
   * ergaenzt: Felder, die PaperOtter nicht kennt (oder die hier fehlen, z. B. der Text), bleiben.
   */
  private void writeMetadata(DocRecord d, List<String> path, String folder) {
    try {
      org.json.JSONObject fresh =
          d.toArchiveMetadata(String.join("/", path), Instant.now().toString(), folder);
      String metaName = d.id + ".json";
      String existingMeta = api.findChild(metaDirId, metaName, false);
      if (existingMeta != null) {
        org.json.JSONObject old = Store.parseObject(api.downloadText(existingMeta));
        mergeMetadata(old, fresh);
        api.updateText(existingMeta, fresh.toString(2), "application/json");
      } else {
        api.uploadText(metaName, metaDirId, fresh.toString(2), "application/json");
      }
    } catch (Exception e) {
      // PDF ist schon sicher in Drive; fehlende Metadaten nur protokollieren
      AppLog.e(ctx, "Metadaten konnten nicht gespeichert werden: " + d.fileName, e);
    }
  }

  /** Alte Felder uebernehmen, die in den neuen fehlen (ausser bewusst geleerten). */
  static void mergeMetadata(org.json.JSONObject old, org.json.JSONObject fresh) {
    java.util.Set<String> cleared =
        new java.util.HashSet<>(java.util.Arrays.asList("amount", "course", "reference", "manual"));
    for (java.util.Iterator<String> it = old.keys(); it.hasNext(); ) {
      String k = it.next();
      if (fresh.has(k) || cleared.contains(k)) continue;
      try {
        fresh.put(k, old.get(k));
      } catch (org.json.JSONException ignored) {
        // egal
      }
    }
    // urspruenglich abgelegt bleibt urspruenglich abgelegt
    for (String k : new String[] {"saved", "created"}) {
      if (old.has(k) && !old.optString(k).isEmpty()) {
        try {
          fresh.put(k, old.get(k));
        } catch (org.json.JSONException ignored) {
          // egal
        }
      }
    }
  }

  /**
   * Zielordner fuer ein Dokument ermitteln (und anlegen); fuellt path mit den Ordnernamen.
   * Profil, Kategorie und Typ werden ueber die UUID gefunden, sonst ueber den Namen.
   */
  private String targetFolder(DocRecord d, List<String> path) throws Exception {
    ArchiveConfig.Item profile = resolve(config.profiles, d.profileId, d.profile);
    ArchiveConfig.Item category = resolve(config.categories, d.categoryId, d.category);
    ArchiveConfig.Item type = resolve(config.types, d.typeId, d.docType);
    d.profileId = profile.id;
    d.profile = profile.name;
    d.categoryId = category.id;
    d.category = category.name;
    d.typeId = type.id;
    d.docType = type.name;

    // Aus Drive aufgenommen und am bisherigen Ort gelassen (Ordner gibt es noch)
    if (!d.keepFolderId.isEmpty() && api.folderExists(d.keepFolderId)) {
      for (String p : d.keepFolderPath.split(" / ")) if (!p.trim().isEmpty()) path.add(p.trim());
      return d.keepFolderId;
    }

    String folder = rootId;
    if (s.profileFolders()) {
      folder = taggedFolder(rootId, profile, "profile");
      path.add(profile.name);
    }
    // Ordnerkette des Ablage-Profils, z. B. 07 Arbeit / Lohnabrechnungen
    for (ArchiveConfig.Item c : config.chain(category)) {
      folder = taggedFolder(folder, c, "category");
      path.add(c.name);
    }
    String course = ArchiveConfig.clean(d.course);
    if (category.course && !course.isEmpty()) {
      folder = api.findOrCreateFolder(folder, course);
      path.add(course);
    }
    for (String extra : autoSubfolders(s, config, category, profile, d)) {
      folder = api.findOrCreateFolder(folder, extra);
      path.add(extra);
    }
    return folder;
  }

  /**
   * Automatische Unterordner unterhalb des Ordners: Person (Profil) und/oder Jahr, je nach
   * Einstellung des Ordners bzw. der globalen Einstellung "Ordner je Jahr".
   */
  static List<String> autoSubfolders(
      Settings s, ArchiveConfig config, ArchiveConfig.Item category, ArchiveConfig.Item profile, DocRecord d) {
    List<String> out = new ArrayList<>();
    String sub = category.sub == null ? ArchiveConfig.SUB_NONE : category.sub;
    if (category.years && ArchiveConfig.SUB_NONE.equals(sub)) sub = ArchiveConfig.SUB_YEAR;
    boolean person =
        ArchiveConfig.SUB_PROFILE.equals(sub) || ArchiveConfig.SUB_PROFILE_YEAR.equals(sub);
    boolean year =
        s.yearFolders()
            || ArchiveConfig.SUB_YEAR.equals(sub)
            || ArchiveConfig.SUB_PROFILE_YEAR.equals(sub);
    if (person && !s.profileFolders() && profile != null) {
      String p = ArchiveConfig.clean(profile.name);
      if (!p.isEmpty()) out.add(p);
    }
    if (year && d.date.length() >= 4) {
      out.add(d.date.substring(0, 4));
    } else if (!year) {
      // Jahresordner, die es schon gibt, auch ohne Einstellung weiterfuehren
      java.time.LocalDate date = null;
      try {
        date = java.time.LocalDate.parse(d.date);
      } catch (Exception e) {
        // ohne gueltiges Datum zaehlt nur das Jahr im Betreff
      }
      String y = ArchiveConfig.yearFolder(config, category, d.subject, date);
      if (!y.isEmpty()) out.add(y);
    }
    return out;
  }

  private static ArchiveConfig.Item resolve(List<ArchiveConfig.Item> list, String id, String name) {
    ArchiveConfig.Item it = ArchiveConfig.byId(list, id);
    if (it == null) it = ArchiveConfig.byName(list, name);
    if (it == null) {
      // Profil unbekannt: Haushalt, sonst der erste Eintrag (00 Eingang)
      it = ArchiveConfig.byName(list, ArchiveConfig.HOUSEHOLD);
      if (it == null) it = list.get(0);
    }
    return it;
  }

  /**
   * Ordner zu einem Archiv-Eintrag finden: erst ueber die UUID (ueberall in Drive), dann ueber den
   * Namen im Elternordner (z. B. vom NAS kopierte Ordner, die dann markiert werden), sonst neu.
   */
  private String taggedFolder(String parentId, ArchiveConfig.Item item, String kind)
      throws IOException {
    String cacheKey = "uuid:" + item.id;
    String nameKey = "name:" + item.id;
    String parentKey = "parent:" + item.id;
    String cached = s.cachedFolderId(cacheKey);
    String lastName = s.cachedFolderId(nameKey);
    String lastParent = s.cachedFolderId(parentKey);
    if (!cached.isEmpty() && item.name.equals(lastName) && parentId.equals(lastParent)) return cached;

    Map<String, String> props = new LinkedHashMap<>();
    props.put(KEY_ID, item.id);
    props.put(KEY_KIND, kind);

    String id;
    DriveApi.Folder found = api.findFolderByProperty(KEY_ID, item.id);
    if (found != null) {
      id = found.id;
      // Name in der Archiv.json geaendert: Ordner nachziehen. Hat jemand den Ordner nur in Drive
      // umbenannt (Archiv-Name unveraendert), bleibt der Drive-Name.
      boolean renamedInConfig = !lastName.isEmpty() && !lastName.equals(item.name);
      if (renamedInConfig && !found.name.equals(item.name)) {
        api.patch(id, item.name, null);
        AppLog.i(ctx, "Ordner umbenannt: " + found.name + " → " + item.name);
      }
      // Im Editor unter einen anderen Ordner verschoben: in Drive nachziehen. Wurde der Ordner nur
      // in Drive verschoben (Profil unveraendert), bleibt er, wo er ist.
      boolean movedInConfig = !lastParent.isEmpty() && !lastParent.equals(parentId);
      if (movedInConfig) {
        try {
          api.move(id, parentId);
          AppLog.i(ctx, "Ordner verschoben: " + item.name);
        } catch (IOException e) {
          AppLog.e(ctx, "Ordner konnte nicht verschoben werden: " + item.name, e);
        }
      }
    } else {
      id = api.findChild(parentId, item.name, true);
      if (id != null) {
        api.patch(id, null, props); // vorhandenen Ordner mit UUID markieren
      } else {
        id = api.createFolder(parentId, item.name, props);
      }
    }
    s.cacheFolderId(cacheKey, id);
    s.cacheFolderId(nameKey, item.name);
    s.cacheFolderId(parentKey, parentId);
    return id;
  }

  /** Zielordner in Drive (gewaehlt oder Standard "PaperOtter"). */
  public String root() throws IOException {
    return rootFolder();
  }

  public DriveApi api() {
    return api;
  }

  private String rootFolder() throws IOException {
    String id = s.rootFolderId();
    if (!id.isEmpty()) {
      String checked = s.cachedFolderId("@root-ok");
      if (!checked.equals(id)) {
        if (!api.folderExists(id)) {
          throw new IllegalStateException(
              "Zielordner in Drive nicht gefunden. Bitte in den Einstellungen neu wählen.");
        }
        s.cacheFolderId("@root-ok", id);
      }
      return id;
    }
    String cached = s.cachedFolderId("@default-root");
    if (!cached.isEmpty()) return cached;
    // Bis Version 1.20 hiess der Standardordner "PaperNest": gibt es ihn schon, bleibt er in Benutzung
    String created = api.findChild("root", "PaperNest", true);
    if (created == null || created.isEmpty()) created = api.findOrCreateFolder("root", "PaperOtter");
    s.cacheFolderId("@default-root", created);
    return created;
  }

  private static String description(DocRecord d) {
    StringBuilder sb = new StringBuilder();
    line(sb, "Betreff", d.subject);
    line(sb, "Absender", d.sender);
    line(sb, "Datum", d.date);
    line(sb, "Typ", d.docType);
    line(sb, "Betrag", d.amount);
    line(sb, "Kurs", d.course);
    line(sb, "Referenz", d.reference);
    for (Map.Entry<String, String> e : d.extras.entrySet()) line(sb, e.getKey(), e.getValue());
    sb.append("Erstellt mit PaperOtter");
    return sb.toString();
  }

  private static void line(StringBuilder sb, String label, String value) {
    if (value != null && !value.isEmpty()) sb.append(label).append(": ").append(value).append('\n');
  }
}
