package de.papernest.drive;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Ein gespeichertes Dokument mit seinen Angaben und dem Upload-Status.
 *
 * <p>Wie im Original hat jedes Dokument eine UUID ({@link #id}) und verweist ueber die UUIDs aus
 * der Archiv.json auf Profil, Kategorie und Dokumenttyp. Die Namen werden zusaetzlich gespeichert,
 * damit die Liste auch ohne Archiv lesbar bleibt.
 */
public final class DocRecord {

  public static final String WAITING = "WAITING"; // wartet auf Upload
  public static final String UPLOADING = "UPLOADING";
  public static final String DONE = "DONE";
  public static final String ERROR = "ERROR";
  /** Wird gerade zusammengefuegt/getrennt: nicht hochladen. */
  public static final String HOLD = "HOLD";

  public String id;
  public long created;
  public String fileName = "";
  /** true, wenn der Dateiname von Hand eingegeben wurde (Feld "manual" im Original). */
  public boolean manualName;
  public String localPath = "";
  public String textPath = "";
  public String status = WAITING;
  public String message = "";
  public String driveFileId = "";
  public String driveFolderPath = "";
  /** Pfad der Datei auf dem NAS (relativ zur Freigabe), leer = nicht auf dem NAS. */
  public String nasPath = "";
  public long uploadedAt;
  public boolean localDeleted;
  public boolean original; // importiertes PDF, unveraendert
  /**
   * Original in Drive, aus dem dieses Dokument aufgenommen wurde (Eingang / nicht erfasst). Kommt
   * nach dem Ablegen in den Papierkorb von Drive; danach wieder leer.
   */
  public String sourceDriveId = "";
  /**
   * Aus Drive aufgenommen und "am bisherigen Ort lassen": Drive-Ordner-ID und Pfad (mit " / "),
   * in den abgelegt wird statt in den Ordner aus dem Ablage-Profil. Leer = normal ablegen.
   */
  public String keepFolderId = "";
  public String keepFolderPath = "";
  /**
   * Abgelegte Datei in Drive verschwunden: "" = alles gut, "trashed" = im Drive-Papierkorb,
   * "gone" = endgueltig geloescht (siehe {@link DriveApi#fileState}).
   */
  public String driveMissing = "";
  /** Upload trotz gleicher Datei im Zielordner erlauben (vom Nutzer bestaetigt). */
  public boolean allowDuplicate;
  /** Gleiche Datei liegt schon in Drive: deren ID (Upload angehalten, Nutzer entscheidet). */
  public String duplicateOf = "";
  public int pages;
  public long sizeBytes;
  public int quality;

  public String profileId = "";
  public String profile = "";
  public String categoryId = "";
  public String category = "";
  public String typeId = "";
  public String docType = "";

  public String date = ""; // yyyy-MM-dd
  public String sender = "";
  public String subject = "";
  public String amount = ""; // bei Rechnung und Kassenbon
  public String course = ""; // Kurs = optionaler Unterordner (Kategorie mit "course")
  public String reference = ""; // sonst
  /** Zusaetzliche Felder des Dokumenttyps (z. B. Rechnungsnummer), Name -> Wert. */
  public final Map<String, String> extras = new LinkedHashMap<>();

  // ---- Bearbeitungsstand (Fristen, Steuer) ----
  public static final String STATE_NONE = "";
  public static final String STATE_OPEN = "offen";
  public static final String STATE_PAID = "bezahlt";
  public static final String STATE_DONE = "erledigt";
  public static final String[] STATES = {STATE_NONE, STATE_OPEN, STATE_PAID, STATE_DONE};
  public static final String[] STATE_LABELS = {"—", "Offen", "Bezahlt", "Erledigt"};

  /** Frist (yyyy-MM-dd) oder leer. */
  public String due = "";
  /** "", "offen", "bezahlt" oder "erledigt". */
  public String state = STATE_NONE;
  /** Fuer die Steuer wichtig (Steuer-Paket). */
  public boolean tax;
  /** Stand/Frist/Steuer geaendert, Metadaten in Drive/NAS muessen nachgezogen werden. */
  public boolean metaDirty;
  /** Angaben eines abgelegten Dokuments geaendert: Datei verschieben/umbenennen (mit metaDirty). */
  public boolean relocate;
  /** Schon erinnert: 1 = Vorab-Erinnerung, 2 = am Faelligkeitstag/ueberfaellig. */
  public int reminded;

  /** Offen mit Frist? */
  public boolean hasOpenDue() {
    return STATE_OPEN.equals(state) && due.length() == 10;
  }

  /** Kurzer Stand fuer Listen, z. B. "offen · Frist 19.12.2026" (leer, wenn nichts gesetzt). */
  public String stateLabel() {
    StringBuilder sb = new StringBuilder();
    if (!state.isEmpty()) sb.append(state);
    if (due.length() == 10 && !STATE_PAID.equals(state) && !STATE_DONE.equals(state)) {
      if (sb.length() > 0) sb.append(" · ");
      sb.append("Frist ").append(due.substring(8, 10)).append('.').append(due.substring(5, 7)).append('.').append(due, 0, 4);
    }
    if (tax) {
      if (sb.length() > 0) sb.append(" · ");
      sb.append("Steuer");
    }
    return sb.toString();
  }

  /** Archiv-Eintrag (z. B. von einem anderen Handy) als bearbeitbares, abgelegtes Dokument. */
  static DocRecord fromEntry(ArchiveIndex.Entry e, boolean fromNas) {
    DocRecord d = new DocRecord();
    d.id = e.id;
    try {
      d.created = java.time.Instant.parse(e.saved).toEpochMilli();
    } catch (Exception ex) {
      d.created = System.currentTimeMillis();
    }
    d.fileName = e.file;
    d.status = DONE;
    d.driveFileId = fromNas ? "" : e.driveFileId;
    d.driveFolderPath = e.folder.replace("/", " / ");
    if (fromNas && !e.file.isEmpty()) d.nasPath = e.folder.isEmpty() ? e.file : e.folder + "/" + e.file;
    d.localDeleted = true;
    d.pages = e.pages;
    d.profileId = e.profileId;
    d.profile = e.profile;
    d.categoryId = e.categoryId;
    d.category = e.category;
    d.typeId = e.typeId;
    d.docType = e.type;
    d.date = e.date;
    d.sender = e.sender;
    d.subject = e.subject;
    d.amount = e.amount;
    d.course = e.course;
    d.reference = e.reference;
    d.due = e.due;
    d.state = e.state;
    d.tax = e.tax;
    for (String line : e.extras.split("\n")) {
      int c = line.indexOf(": ");
      if (c > 0) d.extras.put(line.substring(0, c), line.substring(c + 2));
    }
    return d;
  }

  public boolean isUploaded() {
    return DONE.equals(status);
  }

  /** Abgelegt, aber die Datei in Drive ist im Papierkorb oder geloescht. */
  public boolean isMissingInDrive() {
    return isUploaded() && !driveMissing.isEmpty() && !driveFileId.isEmpty();
  }

  public String statusLabel() {
    switch (status) {
      case DONE:
        if (DriveApi.STATE_TRASHED.equals(driveMissing)) return "⚠ Im Drive-Papierkorb";
        if (DriveApi.STATE_GONE.equals(driveMissing)) return "⚠ In Google Drive gelöscht";
        if (!nasPath.isEmpty() && !driveFileId.isEmpty()) return "In Google Drive und auf dem NAS";
        if (!nasPath.isEmpty()) return "Auf dem NAS";
        return "In Google Drive";
      case UPLOADING:
        return "Wird übertragen…";
      case HOLD:
        return "Wird bearbeitet…";
      case ERROR:
        if (!duplicateOf.isEmpty()) return "⚠ " + message;
        return "Fehler: " + message;
      default:
        return message.isEmpty() ? "Wartet auf Übertragung" : "Wartet · " + message;
    }
  }

  JSONObject toJson() throws JSONException {
    JSONObject o = new JSONObject();
    o.put("id", id);
    o.put("created", created);
    o.put("fileName", fileName);
    o.put("manualName", manualName);
    o.put("localPath", localPath);
    o.put("textPath", textPath);
    o.put("status", status);
    o.put("message", message);
    o.put("driveFileId", driveFileId);
    o.put("driveFolderPath", driveFolderPath);
    o.put("nasPath", nasPath);
    o.put("due", due);
    o.put("state", state);
    o.put("tax", tax);
    o.put("metaDirty", metaDirty);
    o.put("relocate", relocate);
    o.put("reminded", reminded);
    o.put("uploadedAt", uploadedAt);
    o.put("localDeleted", localDeleted);
    o.put("original", original);
    o.put("sourceDriveId", sourceDriveId);
    o.put("keepFolderId", keepFolderId);
    o.put("keepFolderPath", keepFolderPath);
    o.put("driveMissing", driveMissing);
    o.put("allowDuplicate", allowDuplicate);
    o.put("duplicateOf", duplicateOf);
    o.put("pages", pages);
    o.put("sizeBytes", sizeBytes);
    o.put("quality", quality);
    o.put("profileId", profileId);
    o.put("profile", profile);
    o.put("categoryId", categoryId);
    o.put("category", category);
    o.put("typeId", typeId);
    o.put("docType", docType);
    o.put("date", date);
    o.put("sender", sender);
    o.put("subject", subject);
    o.put("amount", amount);
    o.put("course", course);
    o.put("reference", reference);
    JSONObject ex = new JSONObject();
    for (Map.Entry<String, String> e : extras.entrySet()) ex.put(e.getKey(), e.getValue());
    o.put("extras", ex);
    return o;
  }

  static DocRecord fromJson(JSONObject o) {
    DocRecord d = new DocRecord();
    d.id = o.optString("id");
    d.created = o.optLong("created");
    d.fileName = o.optString("fileName");
    d.manualName = o.optBoolean("manualName");
    d.localPath = o.optString("localPath");
    d.textPath = o.optString("textPath");
    d.status = o.optString("status", WAITING);
    d.message = o.optString("message");
    d.driveFileId = o.optString("driveFileId");
    d.driveFolderPath = o.optString("driveFolderPath");
    d.nasPath = o.optString("nasPath");
    d.due = o.optString("due");
    d.state = o.optString("state");
    d.tax = o.optBoolean("tax");
    d.metaDirty = o.optBoolean("metaDirty");
    d.relocate = o.optBoolean("relocate");
    d.reminded = o.optInt("reminded");
    d.uploadedAt = o.optLong("uploadedAt");
    d.localDeleted = o.optBoolean("localDeleted");
    d.original = o.optBoolean("original");
    d.sourceDriveId = o.optString("sourceDriveId");
    d.keepFolderId = o.optString("keepFolderId");
    d.keepFolderPath = o.optString("keepFolderPath");
    d.driveMissing = o.optString("driveMissing");
    d.allowDuplicate = o.optBoolean("allowDuplicate");
    d.duplicateOf = o.optString("duplicateOf");
    d.pages = o.optInt("pages");
    d.sizeBytes = o.optLong("sizeBytes");
    d.quality = o.optInt("quality");
    d.profileId = o.optString("profileId");
    d.profile = o.optString("profile");
    d.categoryId = o.optString("categoryId");
    d.category = o.optString("category");
    d.typeId = o.optString("typeId");
    d.docType = o.optString("docType");
    d.date = o.optString("date");
    d.sender = o.optString("sender");
    d.subject = o.optString("subject");
    d.amount = o.optString("amount");
    d.course = o.optString("course");
    d.reference = o.optString("reference");
    JSONObject ex = o.optJSONObject("extras");
    if (ex != null) {
      Iterator<String> keys = ex.keys();
      while (keys.hasNext()) {
        String k = keys.next();
        d.extras.put(k, ex.optString(k));
      }
    }
    return d;
  }

  /**
   * Metadaten im Format des Originals fuer {@code .papernest/Metadaten/<id>.json}.
   *
   * @param folder Ablagepfad aus Namen, z. B. "Alex/02 Wohnen"
   */
  /** So viel erkannter Text kommt in die Metadaten (reicht fuer die Suche, haelt sie klein). */
  static final int MAX_META_TEXT = 20000;

  /** Frist, Stand und Steuer in Metadaten schreiben bzw. entfernen. */
  public void putStateFields(JSONObject o) throws JSONException {
    if (due.isEmpty()) o.remove("due");
    else o.put("due", due);
    if (state.isEmpty()) o.remove("state");
    else o.put("state", state);
    if (tax) o.put("tax", true);
    else o.remove("tax");
  }

  /** Erkannter Text (aus der .txt neben der PDF), hoechstens max Zeichen. */
  public String ocrText(int max) {
    if (textPath == null || textPath.isEmpty()) return "";
    java.io.File f = new java.io.File(textPath);
    if (!f.exists()) return "";
    try {
      String t = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
      t = t.replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
      return t.length() > max ? t.substring(0, max) : t;
    } catch (Exception e) {
      return "";
    }
  }

  public JSONObject toArchiveMetadata(String folder, String savedIso, String driveFolderId)
      throws JSONException {
    JSONObject o = new JSONObject();
    o.put("id", id);
    o.put("created", java.time.Instant.ofEpochMilli(created).toString());
    o.put("profileId", profileId);
    o.put("typeId", typeId);
    o.put("categoryId", categoryId);
    o.put("folder", folder);
    o.put("file", fileName);
    o.put("createdLevel", extras.isEmpty() ? "basic" : "advanced");
    o.put("currentLevel", extras.isEmpty() ? "basic" : "advanced");
    o.put("version", 1);
    o.put("date", date);
    o.put("sender", sender);
    o.put("subject", subject);
    if (!amount.isEmpty()) o.put("amount", amount);
    if (!course.isEmpty()) o.put("course", course);
    if (!reference.isEmpty()) o.put("reference", reference);
    if (manualName) o.put("manual", fileName.replaceFirst("(?i)\\.pdf$", ""));
    for (Map.Entry<String, String> e : extras.entrySet()) {
      if (!e.getValue().isEmpty()) o.put(e.getKey(), e.getValue());
    }
    o.put("type", docType);
    o.put("category", category);
    o.put("profile", profile);
    o.put("source", original ? "original" : "scan");
    o.put("quality", quality);
    o.put("pages", pages);
    o.put("saved", savedIso);
    // Ergaenzungen: Frist, Stand, Steuer und erkannter Text (fuer die Suche ohne Google)
    putStateFields(o);
    String text = ocrText(MAX_META_TEXT);
    if (!text.isEmpty()) o.put("text", text);
    // Ergaenzungen fuer Google Drive
    o.put("driveFileId", driveFileId);
    o.put("driveFolderId", driveFolderId);
    return o;
  }
}
