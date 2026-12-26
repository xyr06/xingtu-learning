package com.a3.multi_agent_backend.agent.material;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipFile;

final class PptxSlides {
    private static final String PRESENTATION = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String DRAWING = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String OFFICE_RELATIONSHIPS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE_RELATIONSHIPS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final int MAX_XML_BYTES = 4_000_000;

    private PptxSlides() {}

    static List<String> read(Path file, int maxSlides) {
        try (var zip = new ZipFile(file.toFile())) {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var parser = factory.newDocumentBuilder();

            var presentation = document(zip, "ppt/presentation.xml", parser);
            var ids = presentation.getElementsByTagNameNS(PRESENTATION, "sldId");
            if (ids.getLength() > maxSlides) throw new MaterialException(MaterialFailure.PAGE_LIMIT);
            var relationships = document(zip, "ppt/_rels/presentation.xml.rels", parser)
                    .getElementsByTagNameNS(PACKAGE_RELATIONSHIPS, "Relationship");
            var slides = new HashMap<String, String>();
            for (int index = 0; index < relationships.getLength(); index++) {
                var relation = (Element) relationships.item(index);
                if (!relation.getAttribute("Type").equals(OFFICE_RELATIONSHIPS + "/slide")) continue;
                String target = relation.getAttribute("Target");
                String entry = target.startsWith("/") ? target.substring(1) : "ppt/" + target;
                if (!entry.matches("ppt/slides/[^/\\\\]+\\.xml") || "External".equals(relation.getAttribute("TargetMode"))) {
                    throw new MaterialException(MaterialFailure.CORRUPT_FILE);
                }
                slides.put(relation.getAttribute("Id"), entry);
            }
            var result = new ArrayList<String>();
            for (int index = 0; index < ids.getLength(); index++) {
                String id = ((Element) ids.item(index)).getAttributeNS(OFFICE_RELATIONSHIPS, "id");
                String entry = slides.get(id);
                if (entry == null) throw new MaterialException(MaterialFailure.CORRUPT_FILE);
                result.add(slideText(document(zip, entry, parser)));
            }
            return result;
        } catch (IOException | ParserConfigurationException | SAXException invalid) {
            throw new MaterialException(MaterialFailure.CORRUPT_FILE, invalid);
        }
    }

    private static Document document(ZipFile zip, String name, DocumentBuilder parser) throws IOException, SAXException {
        var entry = zip.getEntry(name);
        if (entry == null) throw new MaterialException(MaterialFailure.CORRUPT_FILE);
        try (var input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_XML_BYTES + 1);
            if (bytes.length > MAX_XML_BYTES) throw new MaterialException(MaterialFailure.TEXT_TOO_LONG);
            return parser.parse(new ByteArrayInputStream(bytes));
        }
    }

    private static String slideText(Document slide) {
        var text = new StringBuilder();
        var paragraphs = slide.getElementsByTagNameNS(DRAWING, "p");
        for (int index = 0; index < paragraphs.getLength(); index++) {
            var runs = ((Element) paragraphs.item(index)).getElementsByTagNameNS(DRAWING, "t");
            for (int run = 0; run < runs.getLength(); run++) text.append(runs.item(run).getTextContent());
            text.append('\n');
        }
        return text.toString();
    }
}
