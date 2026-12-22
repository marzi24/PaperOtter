package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Calendar;
import java.util.UUID;
import org.junit.Test;

/** Zusammenfuegen und Trennen; die Ergebnisse prueft der CI-Bau zusaetzlich mit veraPDF. */
public class PdfToolsTest {

  private static final File OUT = new File("build/pdfa");
  private static final File ICC = new File("src/main/assets/" + PdfA.ICC_ASSET);
  private static final PdfTools.Icc ICC_SOURCE = () -> new FileInputStream(ICC);

  private static DocRecord doc(File dir, int pages) throws Exception {
    DocRecord d = PdfATest.record();
    d.id = UUID.randomUUID().toString();
    File f = new File(dir, d.id + ".pdf");
    try (PDDocument doc = new PDDocument();
        InputStream icc = new FileInputStream(ICC)) {
      for (int i = 0; i < pages; i++) PdfATest.addJpegPage(doc, "seite.jpg", i % 2 == 1);
      PdfA.apply(doc, d, icc, Calendar.getInstance());
      doc.save(f);
    }
    d.localPath = f.getAbsolutePath();
    d.pages = pages;
    return d;
  }

  @Test
  public void zusammenfuegenUndTrennen() throws Exception {
    File dir = Files.createTempDirectory("pn").toFile();
    OUT.mkdirs();
    DocRecord a = doc(dir, 2);
    DocRecord b = doc(dir, 1);
    PdfTools.merge(ICC_SOURCE, a, b);
    assertEquals(3, a.pages);
    assertFalse(new File(b.localPath).exists());
    Files.copy(new File(a.localPath).toPath(), new File(OUT, "pdfa-zusammengefuegt.pdf").toPath(), StandardCopyOption.REPLACE_EXISTING);

    DocRecord c = PdfTools.split(ICC_SOURCE, a, 1);
    assertEquals(1, a.pages);
    assertEquals(2, c.pages);
    assertFalse(c.id.equals(a.id));
    Files.copy(new File(c.localPath).toPath(), new File(OUT, "pdfa-getrennt.pdf").toPath(), StandardCopyOption.REPLACE_EXISTING);
  }
}
