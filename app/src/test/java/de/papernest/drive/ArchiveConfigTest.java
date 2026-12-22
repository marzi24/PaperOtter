package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class ArchiveConfigTest {

  @Test
  public void neuesArchivWieImOriginal() {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    assertEquals(3, c.profiles.size());
    assertEquals("Haushalt", c.profiles.get(2).name);
    assertEquals(12, c.categories.size());
    assertTrue(ArchiveConfig.byName(c.categories, "08 Bildung").course);
    assertFalse(ArchiveConfig.byName(c.categories, "02 Wohnen").course);
    ArchiveConfig.Item rechnung = ArchiveConfig.byName(c.types, "Rechnung");
    assertEquals("[Rechnungsnummer, Kundennummer, Fälligkeit]", rechnung.extra.toString());
    assertFalse(rechnung.education);
    ArchiveConfig.Item notizen = ArchiveConfig.byName(c.types, "Notizen");
    assertTrue(notizen.education);
    assertEquals("[Semester, Dozent, Modul]", notizen.extra.toString());
    assertEquals("[Anmerkung]", ArchiveConfig.byName(c.types, "Brief").extra.toString());
  }

  @Test
  public void speichernUndLesenBehaeltUuids() throws Exception {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    String profileId = c.profiles.get(0).id;
    c.renameProfile(0, "Alex M");
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertEquals(c.id, back.id);
    assertEquals("Alex M", ArchiveConfig.byId(back.profiles, profileId).name);
    assertTrue(ArchiveConfig.byName(back.categories, "08 Bildung").course);
  }

  @Test
  public void jahresordnerJeKategorieBleibtErhalten() throws Exception {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig.Item cat = c.categories.get(1);
    cat.years = true;
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertTrue(ArchiveConfig.byId(back.categories, cat.id).years);
    assertFalse(ArchiveConfig.byId(back.categories, c.categories.get(2).id).years);
    assertTrue(c.sameAs(back));
  }

  @Test
  public void liestArchivDesOriginals() throws Exception {
    String json =
        "{\"version\":1,\"id\":\"0f8fad5b-d9cb-469f-a165-70867728950e\","
            + "\"profiles\":[{\"id\":\"7c9e6679-7425-40de-944b-e07fc1f90ae7\",\"name\":\"Alex\"}],"
            + "\"categories\":[{\"id\":\"1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed\",\"name\":\"08 Bildung\",\"course\":true}],"
            + "\"types\":[{\"id\":\"6ec0bd7f-11c0-43da-975e-2a8ad9ebae0b\",\"name\":\"Rechnung\",\"education\":false,"
            + "\"extra\":\"Rechnungsnummer,Kundennummer,Fälligkeit\"}],\"zusatz\":\"bleibt\"}";
    ArchiveConfig c = ArchiveConfig.parse(json);
    assertNotNull(ArchiveConfig.byId(c.profiles, "7c9e6679-7425-40de-944b-e07fc1f90ae7"));
    assertTrue(c.categories.get(0).course);
    assertEquals(3, c.types.get(0).extra.size());
    assertTrue(c.toJson().contains("zusatz")); // unbekannte Felder bleiben erhalten
  }

  @Test
  public void lehntUngueltigesArchivAb() {
    String[] bad = {
      "{\"version\":2,\"id\":\"0f8fad5b-d9cb-469f-a165-70867728950e\",\"profiles\":[],\"categories\":[],\"types\":[]}",
      "{\"version\":1,\"id\":\"kaputt\",\"profiles\":[],\"categories\":[],\"types\":[]}",
      "{\"version\":1,\"id\":\"0f8fad5b-d9cb-469f-a165-70867728950e\",\"profiles\":[],\"categories\":[],\"types\":[]}",
    };
    for (String b : bad) {
      try {
        ArchiveConfig.parse(b);
        fail("hätte abgelehnt werden müssen: " + b);
      } catch (ArchiveConfig.InvalidException expected) {
        // ok
      }
    }
  }

  @Test
  public void namenWerdenBereinigt() {
    assertEquals("Steuer 2026", ArchiveConfig.clean("  Steuer/2026. "));
    assertEquals(80, ArchiveConfig.clean("x".repeat(100)).length());
  }
}
