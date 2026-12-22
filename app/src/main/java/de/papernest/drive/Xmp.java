package de.papernest.drive;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Baut die XMP-Metadaten fuer ein PDF/A-2b.
 *
 * <p>Enthaelt die Pflichtangaben (pdfaid, Titel, Autor usw. passend zum Info-Bereich des PDFs)
 * und zusaetzlich die PaperOtter-Angaben (Profil, Kategorie, Typ, Datum, Betrag ...) im eigenen
 * Namensraum. Damit PDF/A-Pruefer den eigenen Namensraum akzeptieren, wird er im Bereich
 * pdfaExtension beschrieben. Reines Java, damit es ohne Android getestet werden kann.
 */
public final class Xmp {

  public static final String NS = "https://papernest.de/ns/dokument/1.0/";
  public static final String PREFIX = "pn";

  /** Eigene Felder: Name -> Beschreibung (fuer das Erweiterungsschema). */
  static final Map<String, String> FIELDS = new LinkedHashMap<>();

  static {
    FIELDS.put("DocumentId", "UUID des Dokuments (wie in .papernest/Metadaten)");
    FIELDS.put("Profile", "Profil (Person), dem das Dokument gehoert");
    FIELDS.put("ProfileId", "UUID des Profils aus Archiv.json");
    FIELDS.put("Category", "Kategorie");
    FIELDS.put("CategoryId", "UUID der Kategorie aus Archiv.json");
    FIELDS.put("DocumentType", "Dokumenttyp");
    FIELDS.put("DocumentTypeId", "UUID des Dokumenttyps aus Archiv.json");
    FIELDS.put("DocumentDate", "Datum des Dokuments (JJJJ-MM-TT)");
    FIELDS.put("Sender", "Absender");
    FIELDS.put("Subject", "Betreff");
    FIELDS.put("Amount", "Betrag");
    FIELDS.put("Course", "Kurs");
    FIELDS.put("Reference", "Referenz, z. B. Kunden- oder Rechnungsnummer");
    FIELDS.put("Extras", "Weitere Felder des Dokumenttyps als Name: Wert, durch Semikolon getrennt");
  }

  private Xmp() {}

  /** Inhalt des Info-Bereichs; dieselben Werte muessen im XMP stehen. */
  public static final class Info {
    public String title = "";
    public String author = "";
    public String subject = "";
    public String keywords = "";
    public String creator = "";
    public String producer = "";
    public Date created;
  }

  public static String build(Info info, Map<String, String> fields, TimeZone tz) {
    StringBuilder x = new StringBuilder(4096);
    x.append("<?xpacket begin=\"﻿\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n");
    x.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n");
    x.append("<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");

    // PDF/A-Kennung
    x.append("<rdf:Description rdf:about=\"\" xmlns:pdfaid=\"http://www.aiim.org/pdfa/ns/id/\">\n");
    x.append(" <pdfaid:part>2</pdfaid:part>\n <pdfaid:conformance>B</pdfaid:conformance>\n");
    x.append("</rdf:Description>\n");

    // Dublin Core
    x.append("<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n");
    x.append(" <dc:format>application/pdf</dc:format>\n");
    if (!info.title.isEmpty()) x.append(" <dc:title>").append(alt(info.title)).append("</dc:title>\n");
    if (!info.author.isEmpty()) {
      x.append(" <dc:creator><rdf:Seq><rdf:li>")
          .append(esc(info.author))
          .append("</rdf:li></rdf:Seq></dc:creator>\n");
    }
    if (!info.subject.isEmpty()) {
      x.append(" <dc:description>").append(alt(info.subject)).append("</dc:description>\n");
    }
    x.append("</rdf:Description>\n");

    // PDF-Angaben
    x.append("<rdf:Description rdf:about=\"\" xmlns:pdf=\"http://ns.adobe.com/pdf/1.3/\">\n");
    if (!info.producer.isEmpty()) {
      x.append(" <pdf:Producer>").append(esc(info.producer)).append("</pdf:Producer>\n");
    }
    if (!info.keywords.isEmpty()) {
      x.append(" <pdf:Keywords>").append(esc(info.keywords)).append("</pdf:Keywords>\n");
    }
    x.append("</rdf:Description>\n");

    // Basis-Angaben
    x.append("<rdf:Description rdf:about=\"\" xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\">\n");
    if (!info.creator.isEmpty()) {
      x.append(" <xmp:CreatorTool>").append(esc(info.creator)).append("</xmp:CreatorTool>\n");
    }
    if (info.created != null) {
      String d = date(info.created, tz);
      x.append(" <xmp:CreateDate>").append(d).append("</xmp:CreateDate>\n");
      x.append(" <xmp:ModifyDate>").append(d).append("</xmp:ModifyDate>\n");
      x.append(" <xmp:MetadataDate>").append(d).append("</xmp:MetadataDate>\n");
    }
    x.append("</rdf:Description>\n");

    // Eigene Angaben
    boolean any = false;
    for (Map.Entry<String, String> e : fields.entrySet()) {
      if (e.getValue() != null && !e.getValue().trim().isEmpty() && FIELDS.containsKey(e.getKey())) {
        any = true;
        break;
      }
    }
    if (any) {
      x.append("<rdf:Description rdf:about=\"\" xmlns:")
          .append(PREFIX)
          .append("=\"")
          .append(NS)
          .append("\">\n");
      for (String name : FIELDS.keySet()) {
        String v = fields.get(name);
        if (v == null || v.trim().isEmpty()) continue;
        x.append(" <")
            .append(PREFIX)
            .append(':')
            .append(name)
            .append('>')
            .append(esc(v.trim()))
            .append("</")
            .append(PREFIX)
            .append(':')
            .append(name)
            .append(">\n");
      }
      x.append("</rdf:Description>\n");
      appendExtensionSchema(x);
    }

    x.append("</rdf:RDF>\n</x:xmpmeta>\n");
    // Platz fuer spaetere Aenderungen durch andere Programme
    for (int i = 0; i < 20; i++) {
      x.append("                                                                                \n");
    }
    x.append("<?xpacket end=\"w\"?>");
    return x.toString();
  }

  /** Beschreibung des eigenen Namensraums, wie PDF/A sie fuer fremde Schemata verlangt. */
  private static void appendExtensionSchema(StringBuilder x) {
    x.append("<rdf:Description rdf:about=\"\"")
        .append(" xmlns:pdfaExtension=\"http://www.aiim.org/pdfa/ns/extension/\"")
        .append(" xmlns:pdfaSchema=\"http://www.aiim.org/pdfa/ns/schema#\"")
        .append(" xmlns:pdfaProperty=\"http://www.aiim.org/pdfa/ns/property#\">\n");
    x.append(" <pdfaExtension:schemas><rdf:Bag><rdf:li rdf:parseType=\"Resource\">\n");
    x.append("  <pdfaSchema:schema>PaperOtter Dokumentangaben</pdfaSchema:schema>\n");
    x.append("  <pdfaSchema:namespaceURI>").append(NS).append("</pdfaSchema:namespaceURI>\n");
    x.append("  <pdfaSchema:prefix>").append(PREFIX).append("</pdfaSchema:prefix>\n");
    x.append("  <pdfaSchema:property><rdf:Seq>\n");
    for (Map.Entry<String, String> e : FIELDS.entrySet()) {
      x.append("   <rdf:li rdf:parseType=\"Resource\">")
          .append("<pdfaProperty:name>")
          .append(e.getKey())
          .append("</pdfaProperty:name>")
          .append("<pdfaProperty:valueType>Text</pdfaProperty:valueType>")
          .append("<pdfaProperty:category>external</pdfaProperty:category>")
          .append("<pdfaProperty:description>")
          .append(esc(e.getValue()))
          .append("</pdfaProperty:description></rdf:li>\n");
    }
    x.append("  </rdf:Seq></pdfaSchema:property>\n");
    x.append(" </rdf:li></rdf:Bag></pdfaExtension:schemas>\n");
    x.append("</rdf:Description>\n");
  }

  private static String alt(String s) {
    return "<rdf:Alt><rdf:li xml:lang=\"x-default\">" + esc(s) + "</rdf:li></rdf:Alt>";
  }

  /** XMP-Datum mit Zeitzone, sekundengenau (wie das Datum im Info-Bereich). */
  static String date(Date d, TimeZone tz) {
    SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);
    f.setTimeZone(tz);
    return f.format(d);
  }

  /** Maskiert XML-Sonderzeichen und entfernt Steuerzeichen, die XML nicht erlaubt. */
  static String esc(String s) {
    StringBuilder sb = new StringBuilder(s.length() + 16);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '&':
          sb.append("&amp;");
          break;
        case '<':
          sb.append("&lt;");
          break;
        case '>':
          sb.append("&gt;");
          break;
        case '"':
          sb.append("&quot;");
          break;
        default:
          if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') break;
          if (c == 0xFFFE || c == 0xFFFF) break;
          sb.append(c);
      }
    }
    return sb.toString();
  }
}
