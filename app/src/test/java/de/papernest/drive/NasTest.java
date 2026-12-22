package de.papernest.drive;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import org.junit.Test;

/**
 * Prueft den NAS-Zugriff gegen einen echten Samba-Server. Im CI-Bau wird dafuer vorher ein Samba
 * mit der Freigabe "Dokumente" gestartet (Variablen NAS_TEST_*); lokal ohne Server uebersprungen.
 */
public class NasTest {

  private static Nas connect() throws Exception {
    String host = System.getenv("NAS_TEST_HOST");
    assumeTrue("Kein Test-NAS", host != null && !host.isEmpty());
    return new Nas(
        host,
        System.getenv("NAS_TEST_SHARE"),
        System.getenv("NAS_TEST_USER"),
        System.getenv("NAS_TEST_PASS"),
        10);
  }

  @Test
  public void adresseWirdZusammengesetzt() throws Exception {
    try (Nas n = new Nas("smb://192.168.1.5/", "\\home\\Scans\\", "WORKGROUP\\alex", "x", 5)) {
      assertEquals("smb://192.168.1.5/home/Scans/", n.baseUrl());
    }
  }

  @Test
  public void ablegenLesenUmbenennen() throws Exception {
    try (Nas n = connect()) {
      n.test();
      String dir = "Test-" + UUID.randomUUID().toString().substring(0, 6) + "/Versicherungen ä ö/2026";
      n.mkdirs(dir);
      assertTrue(n.isDir(dir));

      n.writeText(dir + "/a.json", "{\"x\":\"Grüße\"}");
      n.writeText(dir + "/a.json", "{\"x\":\"neu\"}"); // ersetzen
      assertEquals("{\"x\":\"neu\"}", n.readText(dir + "/a.json"));
      assertNull(n.readText(dir + "/fehlt.json"));

      File local = File.createTempFile("papernest", ".pdf");
      byte[] data = new byte[300_000];
      new java.util.Random(1).nextBytes(data);
      Files.write(local.toPath(), data);
      n.upload(local, dir + "/2026-12-13 Test.pdf");
      try {
        n.upload(local, dir + "/2026-12-13 Test.pdf");
        throw new AssertionError("Ueberschreiben darf nicht klappen");
      } catch (java.io.IOException expected) {
        // gut so
      }
      List<Nas.Entry> l = n.list(dir);
      boolean pdf = false;
      for (Nas.Entry e : l) {
        assertFalse("Zwischendatei uebrig: " + e.name, e.name.endsWith(".part"));
        if (e.name.equals("2026-12-13 Test.pdf")) {
          pdf = true;
          assertEquals(data.length, e.size);
        }
      }
      assertTrue(pdf);

      File back = File.createTempFile("papernest", ".pdf");
      n.download(dir + "/2026-12-13 Test.pdf", back);
      assertArrayEquals(data, Files.readAllBytes(back.toPath()));

      String parent = dir.substring(0, dir.indexOf('/'));
      n.rename(parent + "/Versicherungen ä ö", parent + "/Versicherung", true);
      assertTrue(n.exists(parent + "/Versicherung/2026/2026-12-13 Test.pdf"));
    }
  }

  @Test
  public void falschesPasswortVerstaendlich() throws Exception {
    String host = System.getenv("NAS_TEST_HOST");
    assumeTrue(host != null && !host.isEmpty());
    try (Nas n = new Nas(host, System.getenv("NAS_TEST_SHARE"), System.getenv("NAS_TEST_USER"), "falsch", 10)) {
      n.test();
      throw new AssertionError("Anmeldung haette scheitern muessen");
    } catch (java.io.IOException e) {
      String msg = Nas.explain(e);
      assertTrue(msg, msg.contains("Anmeldung") || msg.contains("verweigert"));
    }
  }
}
