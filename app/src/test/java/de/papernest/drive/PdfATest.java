package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.TimeZone;
import org.junit.Test;

/**
 * Erzeugt Beispiel-PDFs mit PdfA.apply. Der CI-Bau prueft sie danach mit veraPDF (dem
 * Referenz-Pruefprogramm fuer PDF/A) und meldet das Ergebnis als Status "PDF/A".
 */
public class PdfATest {

  private static final File OUT = new File("build/pdfa");
  private static final File ICC = new File("src/main/assets/" + PdfA.ICC_ASSET);

  static DocRecord record() {
    DocRecord d = new DocRecord();
    d.id = "22222222-3333-4444-5555-666666666666";
    d.profile = "Alex";
    d.profileId = "a1";
    d.category = "Wohnen & Energie";
    d.categoryId = "c1";
    d.docType = "Rechnung";
    d.typeId = "t1";
    d.date = "2026-12-13";
    d.sender = "Stadtwerke Mühlenstadt";
    d.subject = "Stromrechnung <Dezember>";
    d.amount = "123,45 €";
    d.extras.put("Rechnungsnummer", "4711");
    return d;
  }

  /** Seite mit JPEG wie in der App (DCT-Bild unveraendert uebernommen). */
  static void addJpegPage(PDDocument doc, String res, boolean gray) throws Exception {
    PDPage page = new PDPage(new PDRectangle(400 * 1.5f, 560 * 1.5f));
    doc.addPage(page);
    PDImageXObject img;
    try (InputStream in = PdfATest.class.getClassLoader().getResourceAsStream(res)) {
      // JPEG-Daten roh uebernehmen (DCT wird nicht neu kodiert)
      com.tom_roush.pdfbox.cos.COSStream cos = doc.getDocument().createCOSStream();
      try (java.io.OutputStream o = cos.createRawOutputStream()) {
        o.write(in.readAllBytes());
      }
      cos.setItem(COSName.FILTER, COSName.DCT_DECODE);
      img = new PDImageXObject(new PDStream(cos), null);
    }
    img.setWidth(400);
    img.setHeight(560);
    img.setBitsPerComponent(8);
    img.setColorSpace(gray ? PDDeviceGray.INSTANCE : PDDeviceRGB.INSTANCE);
    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
      cs.drawImage(img, 0, 0, 600, 840);
    }
  }

  @Test
  public void erzeugtPdfA() throws Exception {
    OUT.mkdirs();
    File f = new File(OUT, "pdfa-beispiel.pdf");
    try (PDDocument doc = new PDDocument();
        InputStream icc = new FileInputStream(ICC)) {
      addJpegPage(doc, "seite.jpg", false);
      addJpegPage(doc, "seite-grau.jpg", true);
      PdfA.apply(doc, record(), icc, PdfA.calendar(TimeZone.getTimeZone("Europe/Berlin"), 1797150000123L));
      doc.save(f);
    }
    try (PDDocument doc = PDDocument.load(f)) {
      assertEquals("Stromrechnung <Dezember>", doc.getDocumentInformation().getTitle());
      assertEquals("Stadtwerke Mühlenstadt", doc.getDocumentInformation().getAuthor());
      assertEquals(1, doc.getDocumentCatalog().getOutputIntents().size());
      assertNotNull(doc.getDocument().getTrailer().getCOSArray(COSName.ID));
      String xmp;
      try (InputStream in = doc.getDocumentCatalog().getMetadata().createInputStream()) {
        xmp = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
      assertTrue(xmp.contains("<pdfaid:part>2</pdfaid:part>"));
      assertTrue(xmp.contains("<pn:Amount>123,45 €</pn:Amount>"));
      assertTrue(xmp.contains("Stromrechnung &lt;Dezember&gt;"));
    }
  }

  /** Schwarzweiss-Seite als 1-Bit-Bild (wie beim Filter "Schwarzweiss"). */
  @Test
  public void schwarzweissSeite() throws Exception {
    OUT.mkdirs();
    File f = new File(OUT, "pdfa-schwarzweiss.pdf");
    int w = 800;
    int h = 1100;
    int[] px = new int[w * h];
    for (int i = 0; i < px.length; i++) {
      int x = i % w;
      int y = i / w;
      px[i] = (y % 30 < 4 && x % 60 < 40) ? 0xFF000000 : 0xFFFFFFFF;
    }
    try (PDDocument doc = new PDDocument();
        InputStream icc = new FileInputStream(ICC)) {
      PDPage page = new PDPage(new PDRectangle(595, 818));
      doc.addPage(page);
      PDImageXObject img = PdfBuilder.bitonalImage(doc, ImageFilters.packBits(px, w, h, 128), w, h);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.drawImage(img, 0, 0, 595, 818);
      }
      PdfA.apply(doc, record(), icc, PdfA.calendar(TimeZone.getTimeZone("Europe/Berlin"), 1797150000000L));
      doc.save(f);
    }
    assertTrue("1-Bit-Seite sollte klein sein: " + f.length(), f.length() < 60_000);
  }

  @Test
  public void angabenNachtraeglichAendern() throws Exception {
    OUT.mkdirs();
    File f = new File(OUT, "pdfa-geaendert.pdf");
    DocRecord d = record();
    try (PDDocument doc = new PDDocument();
        InputStream icc = new FileInputStream(ICC)) {
      addJpegPage(doc, "seite.jpg", false);
      PdfA.apply(doc, d, icc, PdfA.calendar(TimeZone.getTimeZone("UTC"), 1797150000000L));
      doc.save(f);
    }
    d.sender = "Neuer Absender";
    d.subject = "";
    File g = new File(OUT, "pdfa-geaendert2.pdf");
    try (PDDocument doc = PDDocument.load(f)) {
      PdfA.apply(doc, d, null, PdfA.calendar(TimeZone.getTimeZone("Europe/Berlin"), 1797160000000L));
      doc.save(g);
    }
    f.delete();
    try (PDDocument doc = PDDocument.load(g)) {
      assertEquals("Neuer Absender", doc.getDocumentInformation().getAuthor());
      assertEquals("Rechnung", doc.getDocumentInformation().getTitle());
      assertEquals(1, doc.getDocumentCatalog().getOutputIntents().size());
    }
  }

  /** Unsichtbarer Text wie die Texterkennung (Helvetica, Darstellungsart "unsichtbar"). */
  @Test
  public void unsichtbarerText() throws Exception {
    com.tom_roush.pdfbox.pdmodel.font.PDFont font;
    try {
      font = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA;
      font.getStringWidth("Test");
    } catch (Throwable t) {
      // Schriftdaten nur in der App verfuegbar: dann diesen Test ueberspringen
      org.junit.Assume.assumeNoException(t);
      return;
    }
    OUT.mkdirs();
    File f = new File(OUT, "pdfa-text.pdf");
    try (PDDocument doc = new PDDocument();
        InputStream icc = new FileInputStream(ICC)) {
      addJpegPage(doc, "seite.jpg", false);
      PDPage page = doc.getPage(0);
      try (PDPageContentStream cs =
          new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, false)) {
        cs.beginText();
        cs.setRenderingMode(com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
        cs.setFont(font, 1f);
        cs.setTextMatrix(new com.tom_roush.pdfbox.util.Matrix(14, 0, 0, 14, 60, 700));
        cs.showText(PdfBuilder.encodable(font, "Rechnung Nr. 4711 – Stadtwerke Mühlenstadt €"));
        cs.endText();
      }
      PdfA.apply(doc, record(), icc, PdfA.calendar(TimeZone.getTimeZone("Europe/Berlin"), 1797150000000L));
      doc.save(f);
    }
    try (PDDocument doc = PDDocument.load(f)) {
      String t = new com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc);
      assertTrue(t, t.contains("Mühlenstadt"));
    }
  }

  @Test
  public void xmlSonderzeichen() {
    assertEquals("a &amp; b &lt;c&gt; &quot;d&quot;", Xmp.esc("a & b <c> \"d\"\u0001"));
  }
}
