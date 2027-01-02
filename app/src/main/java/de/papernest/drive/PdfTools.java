package de.papernest.drive;

import android.content.Context;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Calendar;
import java.util.UUID;

/**
 * PDFs auf dem Handy zusammenfuegen und trennen (nur Dokumente, die noch nicht abgelegt sind).
 * Selbst gescannte PDFs bleiben dabei PDF/A; ist ein importiertes PDF beteiligt, gilt das
 * Ergebnis als "Original" (ohne PDF/A-Kennung).
 */
public final class PdfTools {

  private PdfTools() {}

  /** Liefert das sRGB-Farbprofil (in der App aus den Assets, in Tests aus einer Datei). */
  public interface Icc {
    InputStream open() throws Exception;
  }

  static Icc icc(Context ctx) {
    return () -> ctx.getAssets().open(PdfA.ICC_ASSET);
  }

  public static void merge(Context ctx, DocRecord a, DocRecord b) throws Exception {
    merge(icc(ctx), a, b);
  }

  public static DocRecord split(Context ctx, DocRecord a, int afterPage) throws Exception {
    return split(icc(ctx), a, afterPage);
  }

  /** Seiten von {@code b} hinten an {@code a} anhaengen; {@code b} wird danach geloescht. */
  static void merge(Icc ctx, DocRecord a, DocRecord b) throws Exception {
    File fa = new File(a.localPath);
    File fb = new File(b.localPath);
    File tmp = new File(fa.getParentFile(), fa.getName() + ".neu");
    boolean original = a.original || b.original;
    try (PDDocument da = PDDocument.load(fa);
        PDDocument db = PDDocument.load(fb)) {
      for (PDPage p : db.getPages()) da.importPage(p);
      finish(ctx, da, a, original, !a.original);
      da.save(tmp); // db muss bis hier offen bleiben (Seiten verweisen auf seine Inhalte)
    }
    Files.move(tmp.toPath(), fa.toPath(), StandardCopyOption.REPLACE_EXISTING);
    a.original = original;
    a.pages = pageCount(fa);
    a.sizeBytes = fa.length();
    // erkannten Text anhaengen
    String ta = a.ocrText(Integer.MAX_VALUE);
    String tb = b.ocrText(Integer.MAX_VALUE);
    if (!tb.isEmpty()) {
      File txt = !a.textPath.isEmpty() ? new File(a.textPath) : new File(fa.getParentFile(), a.id + ".txt");
      Store.writeText(txt, ta + "\n\f\n" + tb);
      a.textPath = txt.getAbsolutePath();
    }
    Store.deleteQuietly(b.localPath);
    Store.deleteQuietly(b.textPath);
  }

  /**
   * Nach Seite {@code afterPage} (1-basiert) trennen. Die hinteren Seiten werden ein neues
   * Dokument mit denselben Angaben (zum Nachbearbeiten).
   *
   * @return das neue Dokument (noch nicht gespeichert)
   */
  static DocRecord split(Icc ctx, DocRecord a, int afterPage) throws Exception {
    File fa = new File(a.localPath);
    DocRecord b = DocRecord.fromJson(a.toJson());
    b.id = UUID.randomUUID().toString();
    b.created = System.currentTimeMillis();
    b.driveFileId = "";
    b.nasPath = "";
    b.metaDirty = false;
    b.reminded = 0;
    b.manualName = false;
    b.fileName = NameScheme.render(null, java.time.LocalDate.parse(a.date), a.docType, a.sender, (a.subject + " Teil 2").trim());
    File fb = new File(fa.getParentFile(), b.id + ".pdf");
    File tmpA = new File(fa.getParentFile(), fa.getName() + ".neu");
    try (PDDocument da = PDDocument.load(fa);
        PDDocument db = new PDDocument()) {
      int n = da.getNumberOfPages();
      if (afterPage < 1 || afterPage >= n) throw new IllegalArgumentException("Ungültige Seite");
      for (int i = afterPage; i < n; i++) db.importPage(da.getPage(i));
      finish(ctx, db, b, a.original, false);
      db.save(fb);
      for (int i = n - 1; i >= afterPage; i--) da.removePage(i);
      finish(ctx, da, a, a.original, false);
      da.save(tmpA);
    }
    Files.move(tmpA.toPath(), fa.toPath(), StandardCopyOption.REPLACE_EXISTING);
    a.pages = pageCount(fa);
    a.sizeBytes = fa.length();
    b.localPath = fb.getAbsolutePath();
    b.pages = pageCount(fb);
    b.sizeBytes = fb.length();
    // Text je Teil aus der unsichtbaren Textebene neu lesen
    writeText(a, fa);
    b.textPath = "";
    writeText(b, fb);
    return b;
  }

  private static void writeText(DocRecord d, File pdf) throws Exception {
    String t = PdfBuilder.extractText(pdf, 50);
    File txt = !d.textPath.isEmpty() ? new File(d.textPath) : new File(pdf.getParentFile(), d.id + ".txt");
    Store.writeText(txt, t == null ? "" : t);
    d.textPath = txt.getAbsolutePath();
  }

  /**
   * PDF/A-Angaben neu schreiben. Bei Originalen (importierte PDFs) bleiben deren Angaben; kam ein
   * Original zu einem eigenen PDF/A dazu, wird die PDF/A-Kennung entfernt ({@code strip}).
   */
  private static void finish(Icc ctx, PDDocument doc, DocRecord meta, boolean original, boolean strip)
      throws Exception {
    if (original) {
      if (strip) doc.getDocumentCatalog().setMetadata(null);
      return;
    }
    try (InputStream icc = ctx.open()) {
      PdfA.apply(doc, meta, icc, Calendar.getInstance());
    }
  }

  private static int pageCount(File f) {
    return PdfBuilder.pageCount(f);
  }
}
