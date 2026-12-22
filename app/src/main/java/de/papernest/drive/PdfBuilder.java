package de.papernest.drive;

import android.content.Context;
import android.graphics.BitmapFactory;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.util.Matrix;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Calendar;
import java.util.List;

/**
 * Baut aus den Seitenbildern ein PDF. Der erkannte Text wird unsichtbar ueber das Bild gelegt,
 * so ist das PDF durchsuchbar und Text laesst sich markieren (auch in Google Drive). Das Ergebnis
 * ist ein PDF/A-2b mit den Dokumentangaben in den XMP-Metadaten (siehe {@link PdfA}).
 */
public final class PdfBuilder {

  /** Laengste Seite einer A4-Seite in PDF-Punkten. */
  private static final float A4_LONG = 841.89f;

  private PdfBuilder() {}

  /**
   * @param pages JPEG-Dateien der Seiten
   * @param texts erkannter Text je Seite (Eintraege duerfen null sein)
   */
  public static void build(
      Context ctx, List<File> pages, List<Ocr.PageText> texts, File out, DocRecord meta)
      throws Exception {
    try (PDDocument doc = new PDDocument()) {
      PDFont font = PDType1Font.HELVETICA;
      for (int i = 0; i < pages.size(); i++) {
        File jpg = pages.get(i);
        BitmapFactory.Options b = new BitmapFactory.Options();
        b.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(jpg.getAbsolutePath(), b);
        int imgW = b.outWidth;
        int imgH = b.outHeight;
        float s = A4_LONG / Math.max(imgW, imgH);
        float pageW = imgW * s;
        float pageH = imgH * s;

        PDPage page = new PDPage(new PDRectangle(pageW, pageH));
        doc.addPage(page);
        PDImageXObject img;
        if (isBlackWhite(jpg)) {
          // Schwarzweiss-Filter: als 1-Bit-Bild einbetten (viel kleiner, gestochen scharf)
          android.graphics.Bitmap bmp = BitmapFactory.decodeFile(jpg.getAbsolutePath());
          int[] px = new int[bmp.getWidth() * bmp.getHeight()];
          bmp.getPixels(px, 0, bmp.getWidth(), 0, 0, bmp.getWidth(), bmp.getHeight());
          img = bitonalImage(doc, ImageFilters.packBits(px, bmp.getWidth(), bmp.getHeight(), 128), bmp.getWidth(), bmp.getHeight());
          bmp.recycle();
        } else {
          try (InputStream in = new FileInputStream(jpg)) {
            img = JPEGFactory.createFromStream(doc, in); // JPEG unveraendert uebernehmen
          }
        }
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
          cs.drawImage(img, 0, 0, pageW, pageH);
          Ocr.PageText pt = (texts != null && i < texts.size()) ? texts.get(i) : null;
          if (pt != null && !pt.words.isEmpty()) {
            // Erkennung lief evtl. auf anderer Bildgroesse: Koordinaten umrechnen
            float ts = pageW / pt.width;
            cs.beginText();
            cs.setRenderingMode(RenderingMode.NEITHER);
            for (Ocr.Word w : pt.words) {
              addWord(cs, font, w, ts, pageH);
            }
            cs.endText();
          }
        }
      }
      try (InputStream icc = ctx.getAssets().open(PdfA.ICC_ASSET)) {
        PdfA.apply(doc, meta, icc, Calendar.getInstance());
      }
      doc.save(out);
    }
  }

  /** Seitenbilder mit Schwarzweiss-Filter tragen "_sw" im Namen (siehe ScanActivity). */
  static boolean isBlackWhite(File f) {
    return f.getName().contains("_sw.");
  }

  /** 1-Bit-Bild (gepackt wie {@link ImageFilters#packBits}) als Flate-komprimiertes PDF-Bild. */
  static PDImageXObject bitonalImage(PDDocument doc, byte[] packed, int w, int h) throws java.io.IOException {
    java.util.zip.Deflater def = new java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION);
    com.tom_roush.pdfbox.cos.COSStream cos = doc.getDocument().createCOSStream();
    try (java.io.OutputStream raw = cos.createRawOutputStream();
        java.util.zip.DeflaterOutputStream z = new java.util.zip.DeflaterOutputStream(raw, def)) {
      z.write(packed);
    } finally {
      def.end();
    }
    cos.setItem(com.tom_roush.pdfbox.cos.COSName.FILTER, com.tom_roush.pdfbox.cos.COSName.FLATE_DECODE);
    PDImageXObject img = new PDImageXObject(new com.tom_roush.pdfbox.pdmodel.common.PDStream(cos), null);
    img.setWidth(w);
    img.setHeight(h);
    img.setBitsPerComponent(1);
    img.setColorSpace(com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray.INSTANCE);
    return img;
  }

  private static void addWord(
      PDPageContentStream cs, PDFont font, Ocr.Word w, float s, float pageH) {
    try {
      String text = encodable(font, w.text);
      if (text.isEmpty()) return;
      float boxW = w.box.width() * s;
      float boxH = w.box.height() * s;
      if (boxW <= 0 || boxH <= 0) return;
      float x = w.box.left * s;
      float baseline = pageH - (w.box.bottom * s) + boxH * 0.2f;
      float fontSize = boxH;
      float textW = font.getStringWidth(text) / 1000f * fontSize;
      float scaleX = textW > 0 ? boxW / textW : 1f;
      cs.setFont(font, 1f);
      cs.setTextMatrix(new Matrix(fontSize * scaleX, 0, 0, fontSize, x, baseline));
      cs.showText(text);
    } catch (Exception ignored) {
      // Einzelnes Wort ueberspringen, das Bild ist trotzdem vollstaendig
    }
  }

  /** Entfernt Zeichen, die die Standardschrift nicht kennt (z. B. Emojis). */
  static String encodable(PDFont font, String s) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      try {
        font.encode(String.valueOf(c));
        sb.append(c);
      } catch (Exception e) {
        // unbekanntes Zeichen weglassen
      }
    }
    return sb.toString().trim();
  }

  /**
   * Schreibt geaenderte Angaben (Absender, Betreff ...) in ein selbst erzeugtes PDF, ohne die
   * Seiten neu aufzubauen. Ergebnis wird erst in eine Zwischendatei geschrieben.
   */
  public static void updateMetadata(Context ctx, File pdf, DocRecord meta) throws Exception {
    File tmp = new File(pdf.getParentFile(), pdf.getName() + ".neu");
    try (PDDocument doc = PDDocument.load(pdf);
        InputStream icc = ctx.getAssets().open(PdfA.ICC_ASSET)) {
      PdfA.apply(doc, meta, icc, Calendar.getInstance());
      doc.save(tmp);
    }
    java.nio.file.Files.move(
        tmp.toPath(), pdf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
  }

  /** Liest Text aus einem vorhandenen PDF (fuer importierte PDFs), hoechstens die ersten Seiten. */
  public static String extractText(File pdf, int maxPages) {
    try (PDDocument doc = PDDocument.load(pdf)) {
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setStartPage(1);
      stripper.setEndPage(Math.min(maxPages, doc.getNumberOfPages()));
      return stripper.getText(doc);
    } catch (Exception e) {
      return "";
    }
  }

  public static int pageCount(File pdf) {
    try (PDDocument doc = PDDocument.load(pdf)) {
      return doc.getNumberOfPages();
    } catch (Exception e) {
      return 0;
    }
  }
}
