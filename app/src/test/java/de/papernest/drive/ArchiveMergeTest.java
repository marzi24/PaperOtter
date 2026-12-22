package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArchiveMergeTest {

  @Test
  public void eigeneUndFremdeAenderungenBleibenErhalten() throws Exception {
    ArchiveConfig base = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig local = base.copy();
    ArchiveConfig remote = base.copy();

    // Hier: Kategorie umbenannt und eine neue angelegt
    ArchiveConfig.rename(local.categories, 2, "02 Wohnen und Haus");
    ArchiveConfig.add(local.categories, "12 Haustiere");
    // Anderes Handy: Dokumenttyp ausgeblendet und neues Profil
    ArchiveConfig.byName(remote.types, "Manuskript").hidden = true;
    ArchiveConfig.add(remote.profiles, "Lena");

    ArchiveConfig m = ArchiveConfig.merge(base, local, remote);
    m.validate();
    assertNotNull(ArchiveConfig.byName(m.categories, "02 Wohnen und Haus"));
    assertNotNull(ArchiveConfig.byName(m.categories, "12 Haustiere"));
    assertTrue(ArchiveConfig.byName(m.types, "Manuskript").hidden);
    assertNotNull(ArchiveConfig.byName(m.profiles, "Lena"));
    assertEquals(base.categories.get(2).id, ArchiveConfig.byName(m.categories, "02 Wohnen und Haus").id);
  }

  @Test
  public void gleicherNameMitVerschiedenenUuidsWirdUmbenannt() throws Exception {
    ArchiveConfig base = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig local = base.copy();
    ArchiveConfig remote = base.copy();
    ArchiveConfig.add(local.categories, "12 Auto");
    ArchiveConfig.add(remote.categories, "12 Auto");
    ArchiveConfig m = ArchiveConfig.merge(base, local, remote);
    m.validate();
    assertNotNull(ArchiveConfig.byName(m.categories, "12 Auto"));
    assertNotNull(ArchiveConfig.byName(m.categories, "12 Auto 2"));
  }

  @Test
  public void eigeneSortierungWirdUebernommen() throws Exception {
    ArchiveConfig base = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig local = base.copy();
    local.categories.add(0, local.categories.remove(11)); // "11 Sonstiges" nach oben
    ArchiveConfig m = ArchiveConfig.merge(base, local, base.copy());
    assertEquals("11 Sonstiges", m.categories.get(0).name);
  }

  @Test
  public void ausblendenUndSichtbarkeit() throws Exception {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig.Item k = c.categories.get(3);
    k.hidden = true;
    assertEquals(11, ArchiveConfig.visible(c.categories, null).size());
    assertEquals(12, ArchiveConfig.visible(c.categories, k.id).size());
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertTrue(ArchiveConfig.byId(back.categories, k.id).hidden);
    assertFalse(back.categories.get(0).hidden);
    assertTrue(back.sameAs(c));
  }

  @Test(expected = ArchiveConfig.InvalidException.class)
  public void mindestensEinSichtbarerEintrag() throws Exception {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    for (ArchiveConfig.Item it : c.profiles) it.hidden = true;
    c.validate();
  }

  @Test
  public void geloeschtesProfilBleibtGeloescht() throws Exception {
    ArchiveConfig base = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig local = base.copy();
    ArchiveConfig remote = base.copy();
    String kim = ArchiveConfig.byName(base.profiles, "Kim").id;
    ArchiveConfig.remove(local.profiles, ArchiveConfig.indexOf(local.profiles, kim));
    ArchiveConfig.add(remote.categories, "12 Auto"); // anderswo etwas anderes geaendert

    ArchiveConfig m = ArchiveConfig.merge(base, local, remote);
    m.validate();
    assertEquals(null, ArchiveConfig.byId(m.profiles, kim));
    assertNotNull(ArchiveConfig.byName(m.categories, "12 Auto"));
  }

  @Test
  public void anderswoGeaendertesProfilWirdNichtGeloescht() throws Exception {
    ArchiveConfig base = ArchiveConfig.fresh("Alex", "Kim");
    ArchiveConfig local = base.copy();
    ArchiveConfig remote = base.copy();
    String kim = ArchiveConfig.byName(base.profiles, "Kim").id;
    ArchiveConfig.remove(local.profiles, ArchiveConfig.indexOf(local.profiles, kim));
    ArchiveConfig.rename(remote.profiles, ArchiveConfig.indexOf(remote.profiles, kim), "Kim M");

    ArchiveConfig m = ArchiveConfig.merge(base, local, remote);
    assertEquals("Kim M", ArchiveConfig.byId(m.profiles, kim).name);
  }

  @Test
  public void hoechstensZehnProfileUndEinesBleibt() throws Exception {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim"); // 3 mit Haushalt
    for (int i = 4; i <= ArchiveConfig.MAX_PROFILES; i++) c.addProfile("Profil " + i);
    assertEquals(10, c.profiles.size());
    try {
      c.addProfile("Elf");
      throw new AssertionError("11. Profil darf nicht gehen");
    } catch (ArchiveConfig.InvalidException expected) {
      // gut
    }
    while (c.profiles.size() > 1) ArchiveConfig.remove(c.profiles, 0);
    try {
      ArchiveConfig.remove(c.profiles, 0);
      throw new AssertionError("letztes Profil darf nicht weg");
    } catch (ArchiveConfig.InvalidException expected) {
      // gut
    }
    c.validate();
  }
}
