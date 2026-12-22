package de.papernest.drive;

import com.tom_roush.pdfbox.cos.COSArray;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.cos.COSString;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDDocumentCatalog;
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation;
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDOutputIntent;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

/**
 * Macht aus einem PDF ein Langzeitarchiv-PDF (PDF/A-2b) und schreibt die Dokumentangaben hinein.
 *
 * <p>Noetig dafuer: ein Farbprofil (sRGB, als "OutputIntent"), XMP-Metadaten mit PDF/A-Kennung,
 * die zum Info-Bereich passen, und eine Datei-ID. Die Seiten selbst (JPEG-Bilder plus unsichtbarer
 * Text) erfuellen PDF/A bereits. Nutzt nur PDF-Klassen ohne Android, damit es testbar bleibt.
 */
public final class PdfA {

  public static final String ICC_ASSET = "icc/sRGB.icc";
  private static final String SRGB = "sRGB IEC61966-2.1";
  public static final String TOOL = "PaperOtter";

  private PdfA() {}

  /**
   * @param icc sRGB-Farbprofil (nur beim ersten Mal noetig; null, wenn schon vorhanden)
   * @param now Zeitpunkt fuer Erstellungs-/Aenderungsdatum
   */
  public static void apply(PDDocument doc, DocRecord meta, InputStream icc, Calendar now)
      throws IOException {
    Calendar when = (Calendar) now.clone();
    when.set(Calendar.MILLISECOND, 0); // XMP und Info muessen sekundengenau gleich sein

    Xmp.Info x = info(meta);
    x.created = when.getTime();

    PDDocumentInformation info = new PDDocumentInformation();
    if (!x.title.isEmpty()) info.setTitle(x.title);
    if (!x.author.isEmpty()) info.setAuthor(x.author);
    if (!x.subject.isEmpty()) info.setSubject(x.subject);
    if (!x.keywords.isEmpty()) info.setKeywords(x.keywords);
    info.setCreator(x.creator);
    info.setProducer(x.producer);
    info.setCreationDate(when);
    info.setModificationDate(when);
    doc.setDocumentInformation(info);

    PDDocumentCatalog cat = doc.getDocumentCatalog();
    byte[] xmp = Xmp.build(x, fields(meta), when.getTimeZone()).getBytes(StandardCharsets.UTF_8);
    PDMetadata md = new PDMetadata(doc, new ByteArrayInputStream(xmp));
    cat.setMetadata(md);

    if (cat.getOutputIntents().isEmpty() && icc != null) {
      PDOutputIntent oi = new PDOutputIntent(doc, icc);
      oi.setInfo(SRGB);
      oi.setOutputCondition(SRGB);
      oi.setOutputConditionIdentifier(SRGB);
      oi.setRegistryName("http://www.color.org");
      cat.addOutputIntent(oi);
    }

    // Datei-ID (Pflicht in PDF/A); bleibt beim spaeteren Aendern der Angaben erhalten
    COSArray id = doc.getDocument().getTrailer().getCOSArray(COSName.ID);
    if (id == null || id.size() != 2) {
      byte[] h = md5(meta != null && meta.id != null ? meta.id : UUID.randomUUID().toString());
      COSArray ids = new COSArray();
      ids.add(new COSString(h));
      ids.add(new COSString(h));
      doc.getDocument().getTrailer().setItem(COSName.ID, ids);
    }
    doc.setVersion(1.7f);
  }

  /** Info-Bereich wie bisher: Titel = Betreff, Autor = Absender usw. */
  static Xmp.Info info(DocRecord meta) {
    Xmp.Info x = new Xmp.Info();
    x.creator = TOOL;
    x.producer = TOOL;
    if (meta == null) return x;
    x.title = clean(meta.subject.isEmpty() ? meta.docType : meta.subject);
    x.author = clean(meta.sender);
    x.subject = join(" · ", meta.docType, meta.category);
    x.keywords = join(", ", meta.profile, meta.category, meta.docType);
    return x;
  }

  /** Eigene XMP-Felder (Namensraum pn). */
  static Map<String, String> fields(DocRecord m) {
    Map<String, String> f = new LinkedHashMap<>();
    if (m == null) return f;
    f.put("DocumentId", m.id);
    f.put("Profile", m.profile);
    f.put("ProfileId", m.profileId);
    f.put("Category", m.category);
    f.put("CategoryId", m.categoryId);
    f.put("DocumentType", m.docType);
    f.put("DocumentTypeId", m.typeId);
    f.put("DocumentDate", m.date);
    f.put("Sender", m.sender);
    f.put("Subject", m.subject);
    f.put("Amount", m.amount);
    f.put("Course", m.course);
    f.put("Reference", m.reference);
    StringBuilder ex = new StringBuilder();
    for (Map.Entry<String, String> e : m.extras.entrySet()) {
      if (e.getValue() == null || e.getValue().trim().isEmpty()) continue;
      if (ex.length() > 0) ex.append("; ");
      ex.append(e.getKey()).append(": ").append(e.getValue().trim());
    }
    f.put("Extras", ex.toString());
    return f;
  }

  private static String join(String sep, String... parts) {
    ArrayList<String> l = new ArrayList<>();
    for (String p : parts) {
      if (p != null && !p.trim().isEmpty()) l.add(p.trim());
    }
    return clean(String.join(sep, l));
  }

  /** Info-Bereich und XMP muessen identisch sein: Steuerzeichen vorher entfernen. */
  static String clean(String s) {
    if (s == null) return "";
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0xFFFE || c == 0xFFFF) continue;
      sb.append(c);
    }
    return sb.toString().trim();
  }

  private static byte[] md5(String s) {
    try {
      return MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
    } catch (Exception e) {
      return s.getBytes(StandardCharsets.UTF_8);
    }
  }

  /** Fuer Tests: feste Zeitzone. */
  static Calendar calendar(TimeZone tz, long millis) {
    Calendar c = Calendar.getInstance(tz);
    c.setTimeInMillis(millis);
    return c;
  }
}
