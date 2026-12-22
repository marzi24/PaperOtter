package de.papernest.drive;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Die wenigen Google-Drive-Funktionen, die PaperOtter braucht (Drive REST API v3). */
public final class DriveApi {

  public static final String FOLDER_MIME = "application/vnd.google-apps.folder";
  /** Platzhalter-ID fuer die Liste "Für mich freigegeben". */
  public static final String SHARED = "@shared";
  private static final String API = "https://www.googleapis.com/drive/v3";
  private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";

  /** Fehler mit HTTP-Status von Google. */
  public static final class HttpException extends IOException {
    public final int code;

    HttpException(int code, String body) {
      super("HTTP " + code + ": " + shorten(body));
      this.code = code;
    }

    private static String shorten(String body) {
      try {
        return new JSONObject(body).getJSONObject("error").optString("message", body);
      } catch (Exception e) {
        return body.length() > 200 ? body.substring(0, 200) : body;
      }
    }
  }

  /** Ein Ordner in Drive. */
  public static final class Folder {
    public final String id;
    public final String name;

    Folder(String id, String name) {
      this.id = id;
      this.name = name;
    }
  }

  private final String token;

  public DriveApi(String token) {
    this.token = token;
  }

  /** E-Mail-Adresse des angemeldeten Kontos. */
  public String accountEmail() throws IOException {
    JSONObject o = getJson(API + "/about?fields=user(emailAddress,displayName)");
    return o.optJSONObject("user") != null ? o.optJSONObject("user").optString("emailAddress") : "";
  }

  /** Unterordner eines Ordners ("root" = Meine Ablage), alphabetisch. */
  public List<Folder> listFolders(String parentId) throws IOException {
    List<Folder> out = new ArrayList<>();
    // "@shared" = Ordner, die andere fuer mich freigegeben haben ("Für mich freigegeben")
    String q =
        SHARED.equals(parentId)
            ? "sharedWithMe=true and mimeType='" + FOLDER_MIME + "' and trashed=false"
            : "'" + escape(parentId) + "' in parents and mimeType='" + FOLDER_MIME + "' and trashed=false";
    String pageToken = null;
    do {
      String url =
          API
              + "/files?q="
              + enc(q)
              + "&orderBy=name&pageSize=200&fields="
              + enc("nextPageToken,files(id,name)")
              + (pageToken != null ? "&pageToken=" + enc(pageToken) : "");
      JSONObject o = getJson(url);
      JSONArray files = o.optJSONArray("files");
      if (files != null) {
        for (int i = 0; i < files.length(); i++) {
          JSONObject f = files.optJSONObject(i);
          out.add(new Folder(f.optString("id"), f.optString("name")));
        }
      }
      pageToken = o.optString("nextPageToken", null);
      if (pageToken != null && pageToken.isEmpty()) pageToken = null;
    } while (pageToken != null);
    return out;
  }

  /** Eine Datei mit Aenderungszeit (fuer die Archiv-Ansicht). */
  public static final class FileInfo {
    public final String id;
    public final String name;
    public final String modified;

    public FileInfo(String id, String name, String modified) {
      this.id = id;
      this.name = name;
      this.modified = modified;
    }
  }

  /** Alle Dateien (keine Ordner) direkt in einem Ordner, mit Aenderungszeit. */
  public List<FileInfo> listFiles(String parentId) throws IOException {
    return query(
        "'" + escape(parentId) + "' in parents and mimeType!='" + FOLDER_MIME + "' and trashed=false",
        1000);
  }

  /**
   * Volltextsuche von Google Drive in PDFs (Drive durchsucht auch den unsichtbaren Text der
   * Scans). Liefert hoechstens 1000 Treffer.
   */
  public List<FileInfo> searchPdfText(String term) throws IOException {
    return query(
        "fullText contains '" + escape(term) + "' and mimeType='application/pdf' and trashed=false",
        1000);
  }

  private List<FileInfo> query(String q, int limit) throws IOException {
    List<FileInfo> out = new ArrayList<>();
    String pageToken = null;
    do {
      String url =
          API
              + "/files?q="
              + enc(q)
              + "&pageSize=1000&supportsAllDrives=true&includeItemsFromAllDrives=true&fields="
              + enc("nextPageToken,files(id,name,modifiedTime)")
              + (pageToken != null ? "&pageToken=" + enc(pageToken) : "");
      JSONObject o = getJson(url);
      JSONArray files = o.optJSONArray("files");
      if (files != null) {
        for (int i = 0; i < files.length(); i++) {
          JSONObject f = files.optJSONObject(i);
          out.add(new FileInfo(f.optString("id"), f.optString("name"), f.optString("modifiedTime")));
        }
      }
      pageToken = o.optString("nextPageToken", null);
      if (pageToken != null && pageToken.isEmpty()) pageToken = null;
    } while (pageToken != null && out.size() < limit);
    return out;
  }

  /** Datei mit erstem Elternordner, Groesse und App-Eigenschaften (fuer Eingang/Nicht erfasst). */
  public static final class Item {
    public final String id;
    public final String name;
    public final String modified;
    public final String parent;
    public final long size;
    public final Map<String, String> props;

    Item(String id, String name, String modified, String parent, long size, Map<String, String> props) {
      this.id = id;
      this.name = name;
      this.modified = modified;
      this.parent = parent;
      this.size = size;
      this.props = props;
    }
  }

  /** Alle Ordner (nicht im Papierkorb) mit Elternordner. */
  public List<Item> listAllFolders() throws IOException {
    return items("mimeType='" + FOLDER_MIME + "' and trashed=false and 'me' in owners");
  }

  /** Alle sichtbaren Ordner, auch geteilte (fuer "Struktur einlesen": eine Abfrage statt vieler). */
  public List<Item> listAllFoldersAnyOwner() throws IOException {
    return items("mimeType='" + FOLDER_MIME + "' and trashed=false");
  }

  /** Alle PDFs (nicht im Papierkorb) mit Elternordner und App-Eigenschaften. */
  public List<Item> listAllPdfs() throws IOException {
    return items("mimeType='application/pdf' and trashed=false and 'me' in owners");
  }

  /** PDFs direkt in einem Ordner. */
  public List<Item> listPdfs(String parentId) throws IOException {
    return items(
        "'" + escape(parentId) + "' in parents and mimeType='application/pdf' and trashed=false");
  }

  private List<Item> items(String q) throws IOException {
    List<Item> out = new ArrayList<>();
    String pageToken = null;
    do {
      String url =
          API
              + "/files?q="
              + enc(q)
              + "&spaces=drive&pageSize=1000&fields="
              + enc("nextPageToken,files(id,name,modifiedTime,parents,size,appProperties)")
              + (pageToken != null ? "&pageToken=" + enc(pageToken) : "");
      JSONObject o = getJson(url);
      JSONArray files = o.optJSONArray("files");
      if (files != null) {
        for (int i = 0; i < files.length(); i++) {
          JSONObject f = files.optJSONObject(i);
          if (f == null) continue;
          JSONArray parents = f.optJSONArray("parents");
          String parent = parents != null && parents.length() > 0 ? parents.optString(0, "") : "";
          Map<String, String> props = new java.util.HashMap<>();
          JSONObject ap = f.optJSONObject("appProperties");
          if (ap != null) {
            java.util.Iterator<String> keys = ap.keys();
            while (keys.hasNext()) {
              String k = keys.next();
              props.put(k, ap.optString(k));
            }
          }
          long size = 0;
          try {
            size = Long.parseLong(f.optString("size", "0"));
          } catch (NumberFormatException ignored) {
            // Google-Dokumente haben keine Groesse
          }
          out.add(
              new Item(
                  f.optString("id"), f.optString("name"), f.optString("modifiedTime"), parent, size, props));
        }
      }
      pageToken = o.optString("nextPageToken", null);
      if (pageToken != null && pageToken.isEmpty()) pageToken = null;
    } while (pageToken != null);
    return out;
  }

  /** Datei in den Papierkorb von Drive verschieben (30 Tage wiederherstellbar). */
  public void trash(String fileId) throws IOException {
    HttpURLConnection c = open("POST", API + "/files/" + enc(fileId) + "?fields=id&supportsAllDrives=true");
    c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
    c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
    writeBody(c, "{\"trashed\":true}".getBytes(StandardCharsets.UTF_8));
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code == 404) return; // schon weg
    if (code != 200) throw new HttpException(code, body);
  }

  /** Datei liegt normal in Drive. */
  public static final String STATE_OK = "";
  /** Datei liegt im Papierkorb von Drive (noch wiederherstellbar). */
  public static final String STATE_TRASHED = "trashed";
  /** Datei gibt es nicht mehr (endgueltig geloescht oder kein Zugriff mehr). */
  public static final String STATE_GONE = "gone";

  /** Zustand einer Datei: {@link #STATE_OK}, {@link #STATE_TRASHED} oder {@link #STATE_GONE}. */
  public String fileState(String fileId) throws IOException {
    try {
      JSONObject o =
          getJson(API + "/files/" + enc(fileId) + "?supportsAllDrives=true&fields=" + enc("id,trashed"));
      return o.optBoolean("trashed") ? STATE_TRASHED : STATE_OK;
    } catch (HttpException e) {
      if (e.code == 404) return STATE_GONE;
      throw e; // Netz- oder Anmeldefehler weitergeben
    }
  }

  /** Datei aus dem Papierkorb von Drive zurueckholen. */
  public void untrash(String fileId) throws IOException {
    HttpURLConnection c = open("POST", API + "/files/" + enc(fileId) + "?fields=id&supportsAllDrives=true");
    c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
    c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
    writeBody(c, "{\"trashed\":false}".getBytes(StandardCharsets.UTF_8));
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code != 200) throw new HttpException(code, body);
  }

  /** IDs aller sichtbaren PDFs, die (nicht) im Papierkorb liegen – nur IDs, daher schnell. */
  public java.util.Set<String> pdfIds(boolean trashed) throws IOException {
    java.util.Set<String> out = new java.util.HashSet<>();
    String q = "mimeType='application/pdf' and trashed=" + trashed;
    String pageToken = null;
    do {
      JSONObject o =
          getJson(
              API + "/files?q=" + enc(q) + "&spaces=drive&pageSize=1000&fields="
                  + enc("nextPageToken,files(id)")
                  + (pageToken != null ? "&pageToken=" + enc(pageToken) : ""));
      JSONArray files = o.optJSONArray("files");
      if (files != null) {
        for (int i = 0; i < files.length(); i++) {
          JSONObject f = files.optJSONObject(i);
          if (f != null) out.add(f.optString("id"));
        }
      }
      pageToken = o.optString("nextPageToken", null);
      if (pageToken != null && pageToken.isEmpty()) pageToken = null;
    } while (pageToken != null);
    return out;
  }

  /** Eine PDF mit gleichem Inhalt (MD5) in einem Ordner, ohne die ausgenommene ID; sonst null. */
  public Folder findSamePdf(String parentId, String md5, String exceptId) throws IOException {
    if (md5 == null || md5.isEmpty()) return null;
    String q =
        "'" + escape(parentId) + "' in parents and mimeType='application/pdf' and trashed=false";
    String pageToken = null;
    do {
      JSONObject o =
          getJson(
              API + "/files?q=" + enc(q) + "&pageSize=1000&fields="
                  + enc("nextPageToken,files(id,name,md5Checksum)")
                  + (pageToken != null ? "&pageToken=" + enc(pageToken) : ""));
      JSONArray files = o.optJSONArray("files");
      if (files != null) {
        for (int i = 0; i < files.length(); i++) {
          JSONObject f = files.optJSONObject(i);
          if (f == null) continue;
          String id = f.optString("id");
          if (id.equals(exceptId)) continue;
          if (md5.equalsIgnoreCase(f.optString("md5Checksum"))) return new Folder(id, f.optString("name"));
        }
      }
      pageToken = o.optString("nextPageToken", null);
      if (pageToken != null && pageToken.isEmpty()) pageToken = null;
    } while (pageToken != null);
    return null;
  }

  /** Sucht einen Unterordner mit diesem Namen, legt ihn sonst an. Gibt die ID zurueck. */
  public String findOrCreateFolder(String parentId, String name) throws IOException {
    String q =
        "'"
            + escape(parentId)
            + "' in parents and name='"
            + escape(name)
            + "' and mimeType='"
            + FOLDER_MIME
            + "' and trashed=false";
    JSONObject o = getJson(API + "/files?q=" + enc(q) + "&pageSize=1&fields=" + enc("files(id)"));
    JSONArray files = o.optJSONArray("files");
    if (files != null && files.length() > 0) return files.optJSONObject(0).optString("id");
    return createFolder(parentId, name);
  }

  public String createFolder(String parentId, String name) throws IOException {
    return createFolder(parentId, name, null);
  }

  /** Prueft, ob ein Ordner noch existiert und nicht im Papierkorb liegt. */
  public boolean folderExists(String id) throws IOException {
    try {
      JSONObject o = getJson(API + "/files/" + enc(id) + "?fields=" + enc("id,trashed"));
      return !o.optBoolean("trashed");
    } catch (HttpException e) {
      if (e.code == 404) return false;
      throw e; // Netz- oder Anmeldefehler weitergeben
    }
  }

  /**
   * Laedt eine PDF-Datei hoch (fortsetzbares Hochladen, auch fuer grosse Dateien).
   *
   * @return ID der neuen Datei in Drive
   */
  public String uploadPdf(
      File file, String name, String parentId, String description, Map<String, String> props)
      throws IOException {
    try (InputStream in = new FileInputStream(file)) {
      return upload(in, file.length(), "application/pdf", name, parentId, description, props);
    }
  }

  /** Laedt eine kleine Textdatei (z. B. JSON) neu hoch. */
  public String uploadText(String name, String parentId, String text, String mime)
      throws IOException {
    byte[] b = text.getBytes(StandardCharsets.UTF_8);
    return upload(new java.io.ByteArrayInputStream(b), b.length, mime, name, parentId, null, null);
  }

  /** Ersetzt den Inhalt einer vorhandenen Datei (z. B. Archiv.json). */
  public void updateText(String fileId, String text, String mime) throws IOException {
    byte[] b = text.getBytes(StandardCharsets.UTF_8);
    HttpURLConnection c = open("POST", UPLOAD + "/" + enc(fileId) + "?uploadType=media&fields=id");
    c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
    c.setRequestProperty("Content-Type", mime);
    writeBody(c, b);
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code != 200) throw new HttpException(code, body);
  }

  /** Liest den Inhalt einer Textdatei. */
  public String downloadText(String fileId) throws IOException {
    HttpURLConnection c = open("GET", API + "/files/" + enc(fileId) + "?alt=media");
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code != 200) throw new HttpException(code, body);
    return body;
  }

  /** Datei (z. B. PDF) herunterladen. */
  public void downloadFile(String fileId, java.io.File dest) throws IOException {
    HttpURLConnection c = open("GET", API + "/files/" + enc(fileId) + "?alt=media");
    int code = c.getResponseCode();
    if (code != 200) {
      String body = readBody(c);
      c.disconnect();
      throw new HttpException(code, body);
    }
    try (java.io.InputStream in = c.getInputStream();
        java.io.OutputStream out = new java.io.FileOutputStream(dest)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    } finally {
      c.disconnect();
    }
  }

  /** Datei oder Ordner mit genau diesem Namen in einem Ordner (null = nicht vorhanden). */
  public String findChild(String parentId, String name, boolean folder) throws IOException {
    String q =
        "'"
            + escape(parentId)
            + "' in parents and name='"
            + escape(name)
            + "' and trashed=false and mimeType"
            + (folder ? "='" : "!='")
            + FOLDER_MIME
            + "'";
    JSONObject o = getJson(API + "/files?q=" + enc(q) + "&pageSize=1&fields=" + enc("files(id)"));
    JSONArray files = o.optJSONArray("files");
    return files != null && files.length() > 0 ? files.optJSONObject(0).optString("id") : null;
  }

  /**
   * Sucht einen Ordner ueberall in Drive ueber seine App-Eigenschaft (z. B. papernestId = UUID).
   * So wird ein Ordner auch gefunden, wenn er in Drive umbenannt oder verschoben wurde.
   */
  public Folder findFolderByProperty(String key, String value) throws IOException {
    return findByProperty(key, value, true);
  }

  /** Datei (folder=false) oder Ordner (folder=true) mit dieser App-Eigenschaft, null = keiner. */
  public Folder findByProperty(String key, String value, boolean folder) throws IOException {
    String q =
        "appProperties has { key='"
            + escape(key)
            + "' and value='"
            + escape(value)
            + "' } and mimeType"
            + (folder ? "='" : "!='")
            + FOLDER_MIME
            + "' and trashed=false";
    JSONObject o =
        getJson(API + "/files?q=" + enc(q) + "&pageSize=1&fields=" + enc("files(id,name)"));
    JSONArray files = o.optJSONArray("files");
    if (files == null || files.length() == 0) return null;
    JSONObject f = files.optJSONObject(0);
    return new Folder(f.optString("id"), f.optString("name"));
  }

  /** Legt einen Ordner mit App-Eigenschaften an. */
  public String createFolder(String parentId, String name, Map<String, String> props)
      throws IOException {
    try {
      JSONObject meta = new JSONObject();
      meta.put("name", name);
      meta.put("mimeType", FOLDER_MIME);
      meta.put("parents", new JSONArray().put(parentId));
      if (props != null && !props.isEmpty()) meta.put("appProperties", propsJson(props));
      JSONObject r = sendJson("POST", API + "/files?fields=id", meta);
      return r.getString("id");
    } catch (org.json.JSONException e) {
      throw new IOException(e);
    }
  }

  /** Name und/oder App-Eigenschaften einer Datei oder eines Ordners aendern. */
  public void patch(String fileId, String newName, Map<String, String> props) throws IOException {
    patch(fileId, newName, null, props);
  }

  /** Name, Beschreibung und/oder App-Eigenschaften aendern (null = unveraendert). */
  public void patch(String fileId, String newName, String description, Map<String, String> props)
      throws IOException {
    try {
      JSONObject meta = new JSONObject();
      if (newName != null) meta.put("name", newName);
      if (description != null) meta.put("description", description);
      if (props != null && !props.isEmpty()) meta.put("appProperties", propsJson(props));
      HttpURLConnection c = open("POST", API + "/files/" + enc(fileId) + "?fields=id");
      c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
      c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
      writeBody(c, meta.toString().getBytes(StandardCharsets.UTF_8));
      int code = c.getResponseCode();
      String body = readBody(c);
      c.disconnect();
      if (code != 200) throw new HttpException(code, body);
    } catch (org.json.JSONException e) {
      throw new IOException(e);
    }
  }

  /** Datei oder Ordner in einen anderen Ordner verschieben (alle bisherigen Eltern entfernen). */
  public void move(String fileId, String newParentId) throws IOException {
    JSONObject info = getJson(API + "/files/" + enc(fileId) + "?fields=" + enc("parents"));
    JSONArray parents = info.optJSONArray("parents");
    StringBuilder remove = new StringBuilder();
    boolean already = false;
    if (parents != null) {
      for (int i = 0; i < parents.length(); i++) {
        String p = parents.optString(i, "");
        if (p.equals(newParentId)) {
          already = true;
          continue;
        }
        if (remove.length() > 0) remove.append(',');
        remove.append(p);
      }
    }
    if (already && remove.length() == 0) return;
    String url =
        API
            + "/files/"
            + enc(fileId)
            + "?fields=id"
            + (already ? "" : "&addParents=" + enc(newParentId))
            + (remove.length() > 0 ? "&removeParents=" + enc(remove.toString()) : "");
    HttpURLConnection c = open("POST", url);
    c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
    c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
    writeBody(c, "{}".getBytes(StandardCharsets.UTF_8));
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code != 200) throw new HttpException(code, body);
  }

  private static JSONObject propsJson(Map<String, String> props) throws org.json.JSONException {
    JSONObject ap = new JSONObject();
    for (Map.Entry<String, String> e : props.entrySet()) {
      ap.put(e.getKey(), limitProperty(e.getKey(), e.getValue()));
    }
    return ap;
  }

  private String upload(
      InputStream data,
      long length,
      String mime,
      String name,
      String parentId,
      String description,
      Map<String, String> props)
      throws IOException {
    try {
      JSONObject meta = new JSONObject();
      meta.put("name", name);
      meta.put("mimeType", mime);
      meta.put("parents", new JSONArray().put(parentId));
      if (description != null && !description.isEmpty()) meta.put("description", description);
      if (props != null && !props.isEmpty()) meta.put("appProperties", propsJson(props));

      // 1. Upload-Sitzung anlegen
      HttpURLConnection c = open("POST", UPLOAD + "?uploadType=resumable&fields=id");
      c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
      c.setRequestProperty("X-Upload-Content-Type", mime);
      c.setRequestProperty("X-Upload-Content-Length", String.valueOf(length));
      writeBody(c, meta.toString().getBytes(StandardCharsets.UTF_8));
      int code = c.getResponseCode();
      if (code != 200) throw new HttpException(code, readBody(c));
      String session = c.getHeaderField("Location");
      c.disconnect();
      if (session == null) throw new IOException("Keine Upload-Adresse erhalten");

      // 2. Daten in einem Stueck senden
      HttpURLConnection u = (HttpURLConnection) new URL(session).openConnection();
      u.setRequestMethod("PUT");
      u.setConnectTimeout(30000);
      u.setReadTimeout(120000);
      u.setDoOutput(true);
      u.setRequestProperty("Content-Type", mime);
      u.setFixedLengthStreamingMode(length);
      try (OutputStream out = u.getOutputStream()) {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = data.read(buf)) > 0) out.write(buf, 0, n);
      }
      code = u.getResponseCode();
      if (code != 200 && code != 201) throw new HttpException(code, readBody(u));
      JSONObject r = new JSONObject(readBody(u));
      u.disconnect();
      return r.getString("id");
    } catch (org.json.JSONException e) {
      throw new IOException(e);
    }
  }

  // Drive erlaubt pro appProperty hoechstens 124 Bytes fuer Schluessel + Wert
  private static String limitProperty(String key, String value) {
    String v = value == null ? "" : value;
    int max = 124 - key.getBytes(StandardCharsets.UTF_8).length;
    while (v.getBytes(StandardCharsets.UTF_8).length > max && !v.isEmpty()) {
      v = v.substring(0, v.length() - 1);
    }
    return v;
  }

  // ---------------- HTTP-Grundlagen ----------------

  private HttpURLConnection open(String method, String url) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setRequestMethod(method);
    c.setConnectTimeout(20000);
    c.setReadTimeout(60000);
    c.setRequestProperty("Authorization", "Bearer " + token);
    return c;
  }

  private JSONObject getJson(String url) throws IOException {
    HttpURLConnection c = open("GET", url);
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code != 200) throw new HttpException(code, body);
    try {
      return new JSONObject(body);
    } catch (org.json.JSONException e) {
      throw new IOException(e);
    }
  }

  private JSONObject sendJson(String method, String url, JSONObject json) throws IOException {
    HttpURLConnection c = open(method, url);
    c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
    writeBody(c, json.toString().getBytes(StandardCharsets.UTF_8));
    int code = c.getResponseCode();
    String body = readBody(c);
    c.disconnect();
    if (code != 200) throw new HttpException(code, body);
    try {
      return new JSONObject(body);
    } catch (org.json.JSONException e) {
      throw new IOException(e);
    }
  }

  private static void writeBody(HttpURLConnection c, byte[] body) throws IOException {
    c.setDoOutput(true);
    c.setFixedLengthStreamingMode(body.length);
    try (OutputStream out = c.getOutputStream()) {
      out.write(body);
    }
  }

  /**
   * Antwort lesen. Bricht die Verbindung bei einer erfolgreichen Antwort mitten im Lesen ab, gibt es
   * eine klare Fehlermeldung statt eines leeren Textes (der sonst als "JSONException: End of input"
   * auftaucht). Bei Fehlerantworten (ab 400) bleibt es beim leeren Text.
   */
  private static String readBody(HttpURLConnection c) throws IOException {
    int code;
    try {
      code = c.getResponseCode();
    } catch (IOException e) {
      throw new IOException("Verbindung unterbrochen (" + e.getMessage() + ")", e);
    }
    try {
      InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
      if (in == null) return "";
      try (InputStream is = in) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString("UTF-8");
      }
    } catch (IOException e) {
      if (code >= 400) return "";
      throw new IOException("Verbindung unterbrochen (" + e.getMessage() + ")", e);
    }
  }

  private static String enc(String s) {
    try {
      return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    } catch (Exception e) {
      return s;
    }
  }

  /** Einfache Anfuehrungszeichen und Backslashes fuer Drive-Suchanfragen maskieren. */
  static String escape(String s) {
    return s.replace("\\", "\\\\").replace("'", "\\'");
  }
}
