package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Ordnerbaum, Namensschema, Regeln und Absender-Kurznamen des Ablage-Profils. */
public class AblageProfilTest {

  private static ArchiveConfig alex() throws Exception {
    ArchiveConfig c = ArchiveConfig.fresh("Alex", "Kim");
    StructureImport.replace(c, StructureImport.householdTemplate());
    return c;
  }

  private static ArchiveConfig.Item path(ArchiveConfig c, String... names) {
    String parent = "";
    ArchiveConfig.Item it = null;
    for (String n : names) {
      it = null;
      for (ArchiveConfig.Item k : c.children(parent)) if (k.name.equals(n)) it = k;
      if (it == null) return null;
      parent = it.id;
    }
    return it;
  }

  @Test
  public void version1WirdUebernommen() throws Exception {
    String v1 =
        "{\"version\":1,\"id\":\"0f8fad5b-d9cb-469f-a165-70867728950e\","
            + "\"profiles\":[{\"id\":\"7c9e6679-7425-40de-944b-e07fc1f90ae7\",\"name\":\"Alex\"}],"
            + "\"categories\":[{\"id\":\"1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed\",\"name\":\"07 Beruf\",\"years\":true}],"
            + "\"types\":[{\"id\":\"6fa459ea-ee8a-3ca4-894e-db77e160355e\",\"name\":\"Brief\",\"education\":false,\"extra\":\"\"}]}";
    ArchiveConfig c = ArchiveConfig.parse(v1);
    assertEquals(ArchiveConfig.SUB_YEAR, c.categories.get(0).sub);
    assertEquals("", c.categories.get(0).parent);
    assertTrue(c.rules.isEmpty());
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertEquals(2, back.version);
    assertTrue(back.toJson().contains("\"years\": true")); // fuer aeltere Apps
  }

  @Test
  public void gleicheNamenInVerschiedenenOrdnern() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item rente = path(c, "04 Finanzen", "Rente");
    ArchiveConfig.Item steuer = path(c, "09 Steuern & Behörden", "Steuererklärung");
    c.addCategory("Alex", rente.id);
    c.addCategory("Alex", steuer.id);
    try {
      c.addCategory("alex", rente.id);
      fail("doppelt am selben Ort");
    } catch (ArchiveConfig.InvalidException expected) {
      // ok
    }
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertNotNull(path(back, "04 Finanzen", "Rente", "Alex"));
    assertNotNull(path(back, "09 Steuern & Behörden", "Steuererklärung", "Alex"));
    back.validate();
  }

  @Test
  public void baumPfadUndKette() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item lohn = path(c, "07 Arbeit", "Lohnabrechnungen");
    assertEquals("07 Arbeit › Lohnabrechnungen", c.displayPath(lohn));
    assertEquals(2, c.chain(lohn).size());
    assertEquals(ArchiveConfig.SUB_YEAR, lohn.sub);
    // Baum-Reihenfolge: Eltern vor Kindern
    List<ArchiveConfig.Node> tree = c.tree();
    int iArbeit = -1, iLohn = -1;
    for (int i = 0; i < tree.size(); i++) {
      if (tree.get(i).item.name.equals("07 Arbeit")) iArbeit = i;
      if (tree.get(i).item == lohn) iLohn = i;
    }
    assertTrue(iArbeit >= 0 && iLohn == iArbeit + 1);
    assertEquals(1, tree.get(iLohn).depth);
  }

  @Test
  public void verschiebenOhneKreis() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item arbeit = path(c, "07 Arbeit");
    ArchiveConfig.Item lohn = path(c, "07 Arbeit", "Lohnabrechnungen");
    try {
      c.moveCategory(arbeit, lohn.id);
      fail("Kreis");
    } catch (ArchiveConfig.InvalidException expected) {
      // ok
    }
    ArchiveConfig.Item finanzen = path(c, "04 Finanzen");
    c.moveCategory(lohn, finanzen.id);
    assertNotNull(path(c, "04 Finanzen", "Lohnabrechnungen"));
    assertNull(path(c, "07 Arbeit", "Lohnabrechnungen"));
    c.validate();
  }

  @Test
  public void verwaisteOrdnerKommenNachOben() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item lohn = path(c, "07 Arbeit", "Lohnabrechnungen");
    lohn.parent = "11111111-2222-3333-4444-555555555555";
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertEquals("", ArchiveConfig.byId(back.categories, lohn.id).parent);
  }

  @Test
  public void namensschemaJeOrdner() throws Exception {
    ArchiveConfig c = alex();
    c.nameScheme = "{datum} {typ} {absender} {betreff}";
    ArchiveConfig.Item arbeit = path(c, "07 Arbeit");
    ArchiveConfig.Item lohn = path(c, "07 Arbeit", "Lohnabrechnungen");
    lohn.scheme = "{monat} {typ} {absender}";
    LocalDate d = LocalDate.of(2026, 3, 31);
    assertEquals(
        "2026-03 Lohnabrechnung Musterfirma.pdf",
        NameScheme.render(c.effectiveScheme(lohn), d, "Lohnabrechnung", "Musterfirma", "März"));
    assertEquals(
        "2025-03-14 Kaufvertrag Fahrrad.pdf",
        NameScheme.render(c.effectiveScheme(arbeit), LocalDate.of(2025, 3, 14), "Kaufvertrag", "", "Fahrrad"));
    assertEquals(
        "2026-03-31 Stadtwerke Strom.pdf",
        NameScheme.render(ArchiveConfig.DEFAULT_SCHEME, d, "Rechnung", "Stadtwerke", "Strom"));
    // Schema bleibt beim Speichern erhalten
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertEquals("{monat} {typ} {absender}", back.effectiveScheme(path(back, "07 Arbeit", "Lohnabrechnungen")));
  }

  @Test
  public void regelnWennDann() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item lohn = path(c, "07 Arbeit", "Lohnabrechnungen");
    FilingRules.Rule r = new FilingRules.Rule();
    r.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, "Musterfirma"));
    r.conditions.add(new FilingRules.Condition(FilingRules.F_TEXT, "Lohnabrechnung, Entgeltabrechnung"));
    r.categoryId = lohn.id;
    r.name = FilingRules.suggestName(r);
    FilingRules.add(c, r);

    FilingRules.Input in =
        new FilingRules.Input("Musterfirma Technik GmbH", "Entgeltabrechnung für März", "Brief", "");
    FilingRules.Rule m = FilingRules.match(c, in);
    assertNotNull(m);
    assertEquals(lohn.id, m.categoryId);
    assertNull(FilingRules.match(c, new FilingRules.Input("Musterfirma Technik", "Urlaubsantrag", "", "")));
    assertNull(FilingRules.match(c, new FilingRules.Input("Musterfirmaschule", "Lohnabrechnung", "", "")));

    // Regel ueberlebt Speichern und Lesen
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertNotNull(FilingRules.match(back, in));
    assertTrue(FilingRules.describe(back, FilingRules.all(back).get(0)).contains("07 Arbeit › Lohnabrechnungen"));

    // Ausgeschaltet: greift nicht
    FilingRules.Rule off = FilingRules.read(back.rules.get(0));
    off.enabled = false;
    FilingRules.write(off, back.rules.get(0));
    assertNull(FilingRules.match(back, in));
  }

  @Test
  public void obersteRegelGewinnt() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item kfz = path(c, "05 Versicherungen", "Kfz");
    ArchiveConfig.Item vers = path(c, "05 Versicherungen");
    FilingRules.Rule a = new FilingRules.Rule();
    a.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, "HUK24"));
    a.conditions.add(new FilingRules.Condition(FilingRules.F_TEXT, "Kfz"));
    a.categoryId = kfz.id;
    FilingRules.add(c, a);
    FilingRules.Rule b = new FilingRules.Rule();
    b.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, "HUK24"));
    b.categoryId = vers.id;
    FilingRules.add(c, b);
    assertEquals(kfz.id, FilingRules.match(c, new FilingRules.Input("HUK24 AG", "Ihre Kfz-Versicherung", "", "")).categoryId);
    assertEquals(vers.id, FilingRules.match(c, new FilingRules.Input("HUK24 AG", "Hausrat", "", "")).categoryId);
  }

  @Test
  public void kurznamenLernen() throws Exception {
    ArchiveConfig c = alex();
    assertTrue(SenderNames.learn(c, "Musterfirma", "Musterfirma Technik GmbH"));
    assertFalse(SenderNames.learn(c, "Musterfirma", "MUSTERFIRMA TECHNIK")); // gleiche Schreibweise
    assertEquals("Musterfirma", SenderNames.shortName(c, "Musterfirma Technik"));
    assertEquals("Musterfirma", SenderNames.shortName(c, "musterfirma technik gmbh"));
    assertEquals("Stadtwerke Musterstadt", SenderNames.shortName(c, "Stadtwerke Musterstadt"));
    // Regel mit Kurzname greift auch bei anderer Schreibweise
    FilingRules.Rule r = new FilingRules.Rule();
    r.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, "Musterfirma"));
    r.categoryId = path(c, "07 Arbeit").id;
    FilingRules.add(c, r);
    assertNotNull(FilingRules.match(c, new FilingRules.Input("Musterfirma Technik GmbH", "", "", "")));
    ArchiveConfig back = ArchiveConfig.parse(c.toJson());
    assertEquals(Arrays.asList("Musterfirma Technik GmbH"), SenderNames.aliases(back.senders.get(0)));
    // Schreibweise wandert zu einem anderen Kurznamen
    assertTrue(SenderNames.learn(back, "Musterfirma Technik", "Musterfirma Technik GmbH"));
    assertEquals("Musterfirma Technik", SenderNames.shortName(back, "Musterfirma Technik GmbH"));
  }

  @Test
  public void strukturEinlesenErgaenzt() throws Exception {
    ArchiveConfig c = alex();
    int before = c.categories.size();
    StructureImport.Folder arbeit = new StructureImport.Folder("07 Arbeit");
    arbeit.add("Lohnabrechnungen").add("2019");
    arbeit.add("Neu");
    StructureImport.Folder hidden = new StructureImport.Folder(".papernest");
    int added = StructureImport.merge(c, Arrays.asList(arbeit, hidden));
    assertEquals(2, added); // "2019" und "Neu"
    assertEquals(before + 2, c.categories.size());
    assertNotNull(path(c, "07 Arbeit", "Lohnabrechnungen", "2019"));
    assertNull(path(c, ".papernest"));
    c.validate();
  }

  @Test
  public void ersetzenBehaeltUuids() throws Exception {
    ArchiveConfig c = alex();
    String lohnId = path(c, "07 Arbeit", "Lohnabrechnungen").id;
    StructureImport.Folder arbeit = new StructureImport.Folder("07 Arbeit");
    arbeit.add("Lohnabrechnungen");
    StructureImport.replace(c, Arrays.asList(arbeit));
    assertEquals(lohnId, path(c, "07 Arbeit", "Lohnabrechnungen").id);
    assertEquals(ArchiveConfig.SUB_YEAR, path(c, "07 Arbeit", "Lohnabrechnungen").sub);
    assertEquals(2, c.categories.size());
  }

  @Test
  public void zusammenfuehrenMitRegelnUndBaum() throws Exception {
    ArchiveConfig base = alex();
    ArchiveConfig local = base.copy();
    ArchiveConfig remote = base.copy();
    // lokal: Regel und Unterordner
    ArchiveConfig.Item lohnL = path(local, "07 Arbeit", "Lohnabrechnungen");
    FilingRules.Rule r = new FilingRules.Rule();
    r.conditions.add(new FilingRules.Condition(FilingRules.F_SENDER, "Musterfirma"));
    r.categoryId = lohnL.id;
    FilingRules.add(local, r);
    local.addCategory("Archiv", lohnL.id);
    local.nameScheme = "{datum} {typ} {absender} {betreff}";
    // anderswo: gleich benannter Ordner an anderer Stelle, Absender
    remote.addCategory("Archiv", path(remote, "02 Wohnen").id);
    SenderNames.learn(remote, "Musterfirma", "Musterfirma Technik GmbH");

    ArchiveConfig m = ArchiveConfig.merge(base, local, remote);
    m.validate();
    assertEquals(1, m.rules.size());
    assertEquals(1, m.senders.size());
    assertNotNull(path(m, "07 Arbeit", "Lohnabrechnungen", "Archiv"));
    assertNotNull(path(m, "02 Wohnen", "Archiv")); // kein " 2", anderer Ort
    assertEquals("{datum} {typ} {absender} {betreff}", m.nameScheme);
  }

  @Test
  public void loeschenNurOhneUnterordner() throws Exception {
    ArchiveConfig c = alex();
    ArchiveConfig.Item arbeit = path(c, "07 Arbeit");
    try {
      c.removeCategory(arbeit);
      fail("hat Unterordner");
    } catch (ArchiveConfig.InvalidException expected) {
      // ok
    }
    c.removeCategory(path(c, "07 Arbeit", "Bewerbungen"));
    assertNull(path(c, "07 Arbeit", "Bewerbungen"));
  }
}
