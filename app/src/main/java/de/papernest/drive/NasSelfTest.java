package de.papernest.drive;

import java.io.File;

/**
 * Selbsttest des NAS-Zugriffs ohne Oberflaeche. Der CI-Bau startet ihn im Android-Emulator mit
 * dem Code der fertigen APK (app_process), um zu pruefen, dass das Verkleinern mit R8 nichts
 * entfernt hat, was jcifs oder BouncyCastle zur Laufzeit brauchen.
 *
 * <p>Aufruf: app_process ... de.papernest.drive.NasSelfTest HOST FREIGABE BENUTZER PASSWORT
 */
public final class NasSelfTest {

  private NasSelfTest() {}

  public static void main(String[] a) throws Exception {
    try (Nas n = new Nas(a[0], a[1], a[2], a[3], 15)) {
      n.test();
      String dir = "geraetetest/Ordner ä";
      n.mkdirs(dir);
      n.writeText(dir + "/x.json", "{\"ok\":true}");
      String back = n.readText(dir + "/x.json");
      if (!"{\"ok\":true}".equals(back)) throw new IllegalStateException("gelesen: " + back);
      File f = File.createTempFile("papernest", ".pdf", new File("/data/local/tmp"));
      java.nio.file.Files.write(f.toPath(), new byte[200_000]);
      String name = "test-" + System.currentTimeMillis() + ".pdf";
      n.upload(f, dir + "/" + name);
      f.delete();
      boolean found = false;
      for (Nas.Entry e : n.list(dir)) found |= e.name.equals(name) && e.size == 200_000;
      if (!found) throw new IllegalStateException("hochgeladene Datei fehlt");
      System.out.println("NASTEST-OK");
    } catch (Throwable t) {
      System.out.println("NASTEST-FEHLER: " + Nas.explain(t));
      t.printStackTrace(System.out);
      System.exit(1);
    }
  }
}
