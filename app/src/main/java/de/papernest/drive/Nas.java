package de.papernest.drive;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbFile;

/**
 * Zugriff auf eine Windows-/SMB-Freigabe (NAS) mit jcifs-ng – so eingestellt wie in PaperNest
 * 0.2.1 (SMB 2.0.2 bis 2.1, ohne DFS). Alle Pfade sind relativ zur Freigabe bzw. zum dort
 * eingestellten Unterordner und nutzen "/" als Trenner.
 */
public final class Nas implements AutoCloseable {

  /** Eintrag beim Auflisten eines Ordners. */
  public static final class Entry {
    public final String name;
    public final boolean dir;
    public final long modified;
    public final long size;

    Entry(String name, boolean dir, long modified, long size) {
      this.name = name;
      this.dir = dir;
      this.modified = modified;
      this.size = size;
    }
  }

  private final CIFSContext ctx;
  private final String base; // smb://host/share/unterordner/

  public Nas(Settings s) throws IOException {
    this(s.nasHost(), s.nasShare(), s.nasUser(), s.nasPassword(), s.nasTimeout());
  }

  public Nas(String host, String share, String user, String password, int timeoutSeconds)
      throws IOException {
    String h = host.trim().replaceFirst("(?i)^smb://", "").replaceAll("/+$", "");
    if (h.isEmpty()) throw new IOException("Keine NAS-Adresse eingestellt");
    StringBuilder b = new StringBuilder("smb://").append(h).append('/');
    for (String part : share.replace('\\', '/').split("/")) {
      String t = part.trim();
      if (!t.isEmpty()) b.append(t).append('/');
    }
    if (b.toString().equals("smb://" + h + "/")) throw new IOException("Keine Freigabe eingestellt");
    base = b.toString();

    Properties p = new Properties();
    p.setProperty("jcifs.smb.client.minVersion", "SMB202");
    p.setProperty("jcifs.smb.client.maxVersion", "SMB210");
    p.setProperty("jcifs.smb.client.useSMB2Negotiation", "true");
    p.setProperty("jcifs.smb.client.dfs.disabled", "true");
    p.setProperty("jcifs.resolveOrder", "DNS");
    String ms = String.valueOf(Math.max(5, timeoutSeconds) * 1000);
    p.setProperty("jcifs.smb.client.connTimeout", ms);
    p.setProperty("jcifs.smb.client.responseTimeout", ms);
    p.setProperty("jcifs.smb.client.soTimeout", String.valueOf(Math.max(5, timeoutSeconds) * 2000));
    p.setProperty("jcifs.smb.client.sessionTimeout", String.valueOf(Math.max(5, timeoutSeconds) * 2000));
    try {
      CIFSContext c = new BaseContext(new PropertyConfiguration(p));
      String u = user == null ? "" : user.trim();
      if (u.isEmpty()) {
        ctx = c.withGuestCrendentials();
      } else {
        String domain = "";
        int i = u.indexOf('\\');
        if (i > 0) {
          domain = u.substring(0, i);
          u = u.substring(i + 1);
        }
        ctx = c.withCredentials(new NtlmPasswordAuthenticator(domain, u, password == null ? "" : password));
      }
    } catch (Exception e) {
      throw new IOException("SMB-Einstellungen ungültig: " + e.getMessage(), e);
    }
  }

  /** Adresse zum Anzeigen, z. B. smb://192.168.1.10/Dokumente/ */
  public String baseUrl() {
    return base;
  }

  private SmbFile f(String rel) throws IOException {
    String r = rel == null ? "" : rel.replace('\\', '/');
    while (r.startsWith("/")) r = r.substring(1);
    return new SmbFile(base + r, ctx);
  }

  private SmbFile dirFile(String rel) throws IOException {
    String r = rel == null ? "" : rel;
    if (!r.isEmpty() && !r.endsWith("/")) r += "/";
    return f(r);
  }

  /** Verbindung und Freigabe pruefen (wirft eine verstaendliche Meldung). */
  public void test() throws IOException {
    try (SmbFile root = dirFile("")) {
      if (!root.exists()) throw new IOException("Freigabe/Ordner nicht gefunden: " + base);
      if (!root.isDirectory()) throw new IOException("Kein Ordner: " + base);
      // Schreibrecht pruefen
      String probe = ".papernest-test-" + UUID.randomUUID() + ".tmp";
      try (SmbFile t = f(probe)) {
        try (OutputStream out = t.openOutputStream()) {
          out.write('x');
        }
        t.delete();
      } catch (IOException e) {
        throw new IOException("Kein Schreibrecht in " + base + " (" + e.getMessage() + ")", e);
      }
    }
  }

  public boolean exists(String rel) throws IOException {
    try (SmbFile x = f(rel)) {
      return x.exists();
    }
  }

  public boolean isDir(String rel) throws IOException {
    try (SmbFile x = dirFile(rel)) {
      return x.exists() && x.isDirectory();
    }
  }

  /** Ordner samt Elternordnern anlegen, falls noetig. */
  public void mkdirs(String rel) throws IOException {
    try (SmbFile x = dirFile(rel)) {
      if (!x.exists()) x.mkdirs();
    }
  }

  /** Datei- oder Ordnernamen im selben Elternordner aendern. */
  public void rename(String fromRel, String toRel, boolean dir) throws IOException {
    try (SmbFile a = dir ? dirFile(fromRel) : f(fromRel);
        SmbFile b = dir ? dirFile(toRel) : f(toRel)) {
      a.renameTo(b);
    }
  }

  public void delete(String rel) throws IOException {
    try (SmbFile x = f(rel)) {
      if (x.exists()) x.delete();
    }
  }

  public List<Entry> list(String relDir) throws IOException {
    List<Entry> out = new ArrayList<>();
    try (SmbFile d = dirFile(relDir)) {
      if (!d.exists()) return out;
      for (SmbFile c : d.listFiles()) {
        try (SmbFile x = c) {
          String n = x.getName();
          boolean dir = n.endsWith("/");
          if (dir) n = n.substring(0, n.length() - 1);
          out.add(new Entry(n, dir, x.lastModified(), dir ? 0 : x.length()));
        }
      }
    }
    return out;
  }

  /** Textdatei lesen; null, wenn es sie nicht gibt. */
  public String readText(String rel) throws IOException {
    try (SmbFile x = f(rel)) {
      if (!x.exists()) return null;
      try (InputStream in = x.openInputStream()) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString("UTF-8");
      }
    }
  }

  /** Textdatei anlegen oder ersetzen (ueber eine Zwischendatei, damit nichts halb geschrieben bleibt). */
  public void writeText(String rel, String text) throws IOException {
    byte[] data = text.getBytes(StandardCharsets.UTF_8);
    String tmp = rel + "." + UUID.randomUUID().toString().substring(0, 8) + ".part";
    try (SmbFile t = f(tmp)) {
      try (OutputStream out = t.openOutputStream()) {
        out.write(data);
      }
      try (SmbFile target = f(rel)) {
        if (target.exists()) target.delete();
        t.renameTo(target);
      }
    } catch (IOException e) {
      try {
        delete(tmp);
      } catch (IOException ignored) {
        // aufraeumen ist nur Kosmetik
      }
      throw e;
    }
  }

  /**
   * Datei hochladen wie im Original: erst als .part schreiben, zuruecklesen und vergleichen, dann
   * umbenennen. Existiert das Ziel schon, wird nichts ueberschrieben.
   */
  public void upload(File local, String rel) throws IOException {
    byte[] want = sha256(new FileInputStream(local));
    String tmp = rel + "." + UUID.randomUUID().toString().substring(0, 8) + ".part";
    try (SmbFile t = f(tmp)) {
      try (InputStream in = new FileInputStream(local);
          OutputStream out = t.openOutputStream()) {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
      }
      byte[] got;
      try (InputStream in = t.openInputStream()) {
        got = sha256(in);
      }
      if (!Arrays.equals(want, got)) {
        t.delete();
        throw new IOException("Prüfung nach dem Kopieren fehlgeschlagen (Datei auf dem NAS weicht ab)");
      }
      try (SmbFile target = f(rel)) {
        if (target.exists()) {
          t.delete();
          throw new IOException("Datei existiert schon: " + rel);
        }
        t.renameTo(target);
      }
    }
  }

  /** Datei vom NAS in eine lokale Datei kopieren. */
  public void download(String rel, File dest) throws IOException {
    try (SmbFile x = f(rel);
        InputStream in = x.openInputStream();
        OutputStream out = new FileOutputStream(dest)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
  }

  private static byte[] sha256(InputStream in) throws IOException {
    try (InputStream i = in) {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = i.read(buf)) > 0) md.update(buf, 0, n);
      return md.digest();
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
  }

  @Override
  public void close() {
    try {
      ctx.close();
    } catch (Exception ignored) {
      // egal
    }
  }

  /** Verstaendliche Meldung zu typischen SMB-Fehlern. */
  public static String explain(Throwable e) {
    String m = String.valueOf(e.getMessage());
    String all = (e.toString() + " " + (e.getCause() != null ? e.getCause().toString() : "")).toLowerCase();
    if (all.contains("logon failure") || all.contains("status_logon_failure")) {
      return "Anmeldung am NAS abgelehnt – Benutzer oder Passwort falsch";
    }
    if (all.contains("access is denied") || all.contains("access_denied")) {
      return "Zugriff verweigert – fehlen dem Benutzer Rechte auf die Freigabe?";
    }
    if (all.contains("bad_network_name") || all.contains("network name cannot be found")) {
      return "Freigabe nicht gefunden – Name prüfen (z. B. \"Dokumente\" oder \"home/Scans\")";
    }
    if (all.contains("timed out") || all.contains("timeout") || all.contains("connect")
        || all.contains("unknownhost") || all.contains("no route")) {
      return "NAS nicht erreichbar – im selben WLAN? Adresse prüfen (" + m + ")";
    }
    return m;
  }
}
