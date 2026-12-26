package com.a3.multi_agent_backend.agent.material;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 文本优先本地抽取；扫描页与图片交给独立资料解析智能体，保留原始页码。
 * 抽取失败以 {@link MaterialException} 抛出稳定失败类别，服务层据此落库并可重试。
 */
@Service
public class AgentMaterialExtractor {
    public static final Set<String> SUPPORTED_EXTENSIONS = Set.of("pdf", "pptx", "docx", "txt", "md", "markdown", "png", "jpg", "jpeg", "webp");
    @org.springframework.beans.factory.annotation.Autowired(required=false) private MaterialParsingAgent parsingAgent;
    private static final int MAX_DOCX_XML = 4_000_000;
    private static final int MIN_PIECE = 80;
    private static final Pattern HEADING = Pattern.compile(
            "^(#{1,6}\\s+|第[一二三四五六七八九十百千0-9]+[章节讲单元]\\s*|\\d+(\\.\\d+){0,3}[.、\\s]\\s*\\S)");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[。！？!?；;\\n])");

    private final int maxPages;
    private final int maxSegments;
    private final int maxSegmentChars;
    private final int maxTotalChars;

    public AgentMaterialExtractor(@Value("${agent.material.max-pages:120}") int maxPages,
                                  @Value("${agent.material.max-segments:400}") int maxSegments,
                                  @Value("${agent.material.max-segment-chars:1000}") int maxSegmentChars,
                                  @Value("${agent.material.max-total-chars:300000}") int maxTotalChars) {
        if (maxPages < 1 || maxSegments < 1 || maxSegmentChars < 100 || maxTotalChars < 1_000) {
            throw new IllegalArgumentException("agent.material limits are invalid");
        }
        this.maxPages = maxPages;
        this.maxSegments = maxSegments;
        this.maxSegmentChars = maxSegmentChars;
        this.maxTotalChars = maxTotalChars;
    }

    public static String normalizeExtension(String extension) {
        return extension == null ? "" : extension.strip().toLowerCase(Locale.ROOT);
    }

    public static boolean isSupported(String extension) {
        return SUPPORTED_EXTENSIONS.contains(normalizeExtension(extension));
    }

    /** 抽取并切分。抛 {@link MaterialException} 表示该文件按失败类别终止。 */
    public Extraction extract(Path file, String extension) {
        String ext = normalizeExtension(extension);
        if (!SUPPORTED_EXTENSIONS.contains(ext)) {
            throw new MaterialException(MaterialFailure.UNSUPPORTED_TYPE);
        }
        if (!Files.isRegularFile(file)) {
            throw new MaterialException(MaterialFailure.CORRUPT_FILE);
        }
        List<Unit> units = switch (ext) {
            case "pdf" -> pdfUnits(file);
            case "pptx" -> slideUnits(file);
            case "docx" -> docxUnits(file);
            case "png", "jpg", "jpeg", "webp" -> imageUnits(file, ext);
            default -> plainUnits(file, "md".equals(ext) || "markdown".equals(ext));
        };
        return segment(units, "pptx".equals(ext));
    }

    private List<Unit> slideUnits(Path file) {
        var slides = PptxSlides.read(file, maxPages);
        List<Unit> units = new ArrayList<>();
        for (int slide = 0; slide < slides.size(); slide++) units.add(new Unit(slide + 1, null, clean(slides.get(slide))));
        return units;
    }

    private List<Unit> pdfUnits(Path file) {
        try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
            if (pdf.isEncrypted()) {
                throw new MaterialException(MaterialFailure.ENCRYPTED_PDF);
            }
            int pages = pdf.getNumberOfPages();
            if (pages > maxPages) {
                throw new MaterialException(MaterialFailure.PAGE_LIMIT);
            }
            PDFTextStripper stripper = new PDFTextStripper();
            List<Unit> units = new ArrayList<>();
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = clean(stripper.getText(pdf));
                if (text.isBlank() && parsingAgent!=null && parsingAgent.supportsVision()) {
                    var box=pdf.getPage(page-1).getCropBox();
                    float scale=Math.min(2f,1600f/Math.max(box.getWidth(),box.getHeight()));
                    var image=new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImage(page-1,scale);
                    var bytes=new java.io.ByteArrayOutputStream();
                    javax.imageio.ImageIO.write(image,"png",bytes);
                    text=clean(parsingAgent.readImage(bytes.toByteArray(),"image/png"));
                }
                units.add(new Unit(page, null, text));
            }
            if (units.isEmpty()) {
                throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
            }
            return units;
        } catch (MaterialException failure) {
            throw failure;
        } catch (InvalidPasswordException encrypted) {
            throw new MaterialException(MaterialFailure.ENCRYPTED_PDF, encrypted);
        } catch (IOException | RuntimeException broken) {
            throw new MaterialException(MaterialFailure.CORRUPT_FILE, broken);
        }
    }

    private List<Unit> docxUnits(Path file) {
        String xml;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry("word/document.xml");
            if (entry == null) {
                throw new MaterialException(MaterialFailure.CORRUPT_FILE);
            }
            try (InputStream input = zip.getInputStream(entry)) {
                byte[] bytes = input.readNBytes(MAX_DOCX_XML + 1);
                if (bytes.length > MAX_DOCX_XML) {
                    throw new MaterialException(MaterialFailure.TEXT_TOO_LONG);
                }
                xml = new String(bytes, StandardCharsets.UTF_8);
            }
        } catch (MaterialException failure) {
            throw failure;
        } catch (IOException | RuntimeException broken) {
            throw new MaterialException(MaterialFailure.CORRUPT_FILE, broken);
        }
        String withBreaks = xml.replaceAll("<w:br[^>]*w:type=\"page\"[^>]*/>", "\f")
                .replace("</w:p>", "\n").replace("</w:tc>", "\t")
                .replaceAll("<w:tab\\s*/>", "\t");
        // 先按分页符切分再清理控制字符，否则换页标记会被当作普通控制字符删除。
        String raw = unescape(withBreaks.replaceAll("<[^>]+>", ""));
        if (clean(raw).isBlank()) {
            if (parsingAgent==null || !parsingAgent.supportsVision()) throw new MaterialException(MaterialFailure.OCR_REQUIRED);
            try (ZipFile zip=new ZipFile(file.toFile())) {
                var units=new ArrayList<Unit>();
                var images=zip.stream().filter(e -> e.getName().startsWith("word/media/") && e.getName().matches("(?i).*\\.(png|jpe?g)$")).toList();
                if (images.size()>maxPages) throw new MaterialException(MaterialFailure.PAGE_LIMIT);
                for (var entry:images) try(var stream=zip.getInputStream(entry)) {
                    byte[] bytes=stream.readNBytes(8_000_001);
                    if (bytes.length>8_000_000) throw new MaterialException(MaterialFailure.FILE_TOO_LARGE);
                    String text=parsingAgent.readImage(bytes,entry.getName().endsWith("png") ? "image/png":"image/jpeg");
                    if (!text.isBlank()) units.add(new Unit(units.size()+1,null,text));
                }
                if (units.isEmpty()) throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
                return units;
            } catch (IOException error) { throw new MaterialException(MaterialFailure.CORRUPT_FILE,error); }
        }
        List<Unit> units = new ArrayList<>();
        int page = 1;
        for (String pageText : raw.split("\f", -1)) {
            String[] paragraphs = pageText.split("\n");
            String heading = null;
            for (String paragraph : paragraphs) {
                String body = clean(paragraph);
                if (body.isEmpty()) {
                    continue;
                }
                String detected = headingOf(body);
                if (detected != null) {
                    heading = detected;
                    body = stripHeadingPrefix(body);
                    if (body.isBlank()) {
                        continue;
                    }
                }
                units.add(new Unit(page, heading, body));
            }
            page++;
        }
        if (units.isEmpty()) {
            throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
        }
        return units;
    }

    private List<Unit> plainUnits(Path file, boolean markdown) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException failure) {
            throw new MaterialException(MaterialFailure.CORRUPT_FILE, failure);
        }
        String text = clean(decode(bytes));
        if (text.isBlank()) {
            throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
        }
        List<Unit> units = new ArrayList<>();
        String heading = null;
        StringBuilder paragraph = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            String stripped = line.strip();
            if (stripped.isEmpty()) {
                flush(units, null, heading, paragraph);
                continue;
            }
            String detected = markdown ? headingOf(stripped) : null;
            if (detected != null) {
                flush(units, null, heading, paragraph);
                heading = detected.strip();
                String remainder = stripHeadingPrefix(stripped);
                if (!remainder.isBlank()) {
                    paragraph.append(remainder).append('\n');
                }
                continue;
            }
            paragraph.append(stripped).append('\n');
        }
        flush(units, null, heading, paragraph);
        if (units.isEmpty()) {
            throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
        }
        return units;
    }

    private List<Unit> imageUnits(Path file,String extension) {
        if (parsingAgent==null || !parsingAgent.supportsVision()) throw new MaterialException(MaterialFailure.OCR_REQUIRED);
        try {
            byte[] bytes=Files.readAllBytes(file);
            if (bytes.length>8_000_000) throw new MaterialException(MaterialFailure.FILE_TOO_LARGE);
            String text=parsingAgent.readImage(bytes,"image/"+(extension.equals("jpg") ? "jpeg":extension));
            if (text.isBlank()) throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
            return List.of(new Unit(1,null,text));
        } catch(IOException e) { throw new MaterialException(MaterialFailure.CORRUPT_FILE,e); }
    }

    private static void flush(List<Unit> units, Integer page, String heading, StringBuilder paragraph) {
        String text = paragraph.toString().strip();
        paragraph.setLength(0);
        if (!text.isEmpty()) {
            units.add(new Unit(page, heading, text));
        }
    }

    Extraction segment(List<Unit> units, boolean slides) {
        List<Segment> segments = new ArrayList<>();
        int totalChars = 0;
        int pageCount = 0;
        for (Unit unit : units) {
            if (unit.pageNo() != null) pageCount = Math.max(pageCount, unit.pageNo());
            if (unit.text().isBlank()) {
                continue;
            }
            totalChars += unit.text().length();
            if (totalChars > maxTotalChars) {
                throw new MaterialException(MaterialFailure.TEXT_TOO_LONG);
            }
            for (String chunk : chunks(unit.text())) {
                if (segments.size() >= maxSegments) {
                    throw new MaterialException(MaterialFailure.SEGMENT_LIMIT);
                }
                int seq = segments.size() + 1;
                String heading = trim(unit.heading(), 120);
                segments.add(new Segment(seq, unit.pageNo(), heading, locator(unit.pageNo(), heading, seq, slides), chunk));
            }
        }
        if (segments.isEmpty()) {
            throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
        }
        int chars = segments.stream().mapToInt(segment -> segment.text().length()).sum();
        return new Extraction(segments, chars, pageCount);
    }

    /** 片段可复现：先按句子边界切，再按上限合并，最后只剩下限保护。 */
    private List<String> chunks(String text) {
        List<String> pieces = new ArrayList<>();
        for (String piece : SENTENCE_END.split(text)) {
            String trimmed = piece.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() <= maxSegmentChars) {
                pieces.add(trimmed);
                continue;
            }
            for (int offset = 0; offset < trimmed.length(); offset += maxSegmentChars) {
                pieces.add(trimmed.substring(offset, Math.min(trimmed.length(), offset + maxSegmentChars)).strip());
            }
        }
        List<String> merged = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String piece : pieces) {
            if (piece.isEmpty()) {
                continue;
            }
            boolean overflow = current.length() > 0 && current.length() + piece.length() + 1 > maxSegmentChars;
            if (overflow) {
                merged.add(current.toString());
                current.setLength(0);
            }
            if (current.length() > 0 && current.charAt(current.length() - 1) != '\n') {
                current.append('\n');
            }
            current.append(piece);
        }
        if (current.length() > 0) {
            merged.add(current.toString());
        }
        if (merged.size() > 1 && merged.get(merged.size() - 1).length() < MIN_PIECE) {
            String tail = merged.remove(merged.size() - 1);
            String head = merged.get(merged.size() - 1);
            if (head.length() + 1 + tail.length() <= maxSegmentChars) {
                merged.set(merged.size() - 1, head + "\n" + tail);
            } else {
                merged.add(tail);
            }
        }
        return merged;
    }

    private static String locator(Integer pageNo, String heading, int seq, boolean slides) {
        if (pageNo != null) {
            return (slides ? "第 " + pageNo + " 张幻灯片" : "第 " + pageNo + " 页") + " · 片段 " + seq;
        }
        if (heading != null && !heading.isBlank()) {
            return "《" + trim(heading, 60) + "》 · 片段 " + seq;
        }
        return "片段 " + seq;
    }

    private static String headingOf(String line) {
        if (line.startsWith("#")) {
            String stripped = line.replaceFirst("^#+\\s*", "");
            return stripped.isBlank() ? null : stripped.strip();
        }
        if (line.length() > 80) {
            return null;
        }
        return HEADING.matcher(line).find() ? line.strip() : null;
    }

    private static String stripHeadingPrefix(String line) {
        return line.replaceFirst("^#+\\s*", "").strip();
    }

    private static String decode(byte[] bytes) {
        String value = decodeStrict(bytes, StandardCharsets.UTF_8);
        if (value == null) {
            value = decodeStrict(bytes, Charset.forName("GB18030"));
        }
        if (value == null) {
            value = new String(bytes, StandardCharsets.UTF_8);
        }
        if (value.startsWith("\uFEFF")) {
            value = value.substring(1);
        }
        return value;
    }

    private static String decodeStrict(byte[] bytes, Charset charset) {
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException undecodable) {
            return null;
        }
    }

    private static String clean(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n').replace('\u00a0', ' ')
                .replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "")
                .replaceAll("\\n{3,}", "\n\n").strip();
    }

    private static String unescape(String text) {
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() <= max ? stripped : stripped.substring(0, max);
    }

    public record Unit(Integer pageNo, String heading, String text) {
    }

    public record Segment(int seq, Integer pageNo, String heading, String locator, String text) {
    }

    public record Extraction(List<Segment> segments, int charCount, int pageCount) {
    }
}
