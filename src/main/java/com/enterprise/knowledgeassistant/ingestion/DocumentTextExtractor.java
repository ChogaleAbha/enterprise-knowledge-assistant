package com.enterprise.knowledgeassistant.ingestion;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.enterprise.knowledgeassistant.document.DocumentStorage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DocumentTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(DocumentTextExtractor.class);

    private final DocumentStorage documentStorage;
    private final IngestionProperties properties;
    private final DocumentTextNormalizer normalizer;

    public DocumentTextExtractor(
            DocumentStorage documentStorage,
            IngestionProperties properties,
            DocumentTextNormalizer normalizer) {
        this.documentStorage = documentStorage;
        this.properties = properties;
        this.normalizer = normalizer;
    }

    public List<ExtractedTextSegment> extract(
            java.util.UUID documentId,
            String storageKey,
            String contentType) {
        Path stagedFile = null;
        try {
            Files.createDirectories(properties.tempDirectory());
            String extension = extensionFor(contentType);
            stagedFile = Files.createTempFile(properties.tempDirectory(), "eka-ingest-", extension);
            try (var input = documentStorage.open(storageKey)) {
                Files.copy(input, stagedFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return switch (contentType) {
                case "application/pdf" -> extractPdf(stagedFile);
                case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ->
                        extractDocx(stagedFile);
                case "text/plain" -> extractText(stagedFile);
                default -> throw new DocumentExtractionException("Unsupported stored document format", null);
            };
        } catch (DocumentExtractionException exception) {
            throw exception;
        } catch (IOException | InvalidFormatException | RuntimeException exception) {
            log.warn("Document text extraction failed for document {}", documentId, exception);
            throw new DocumentExtractionException("Document could not be extracted", exception);
        } finally {
            if (stagedFile != null) {
                try {
                    Files.deleteIfExists(stagedFile);
                } catch (IOException exception) {
                    log.warn("Failed to remove temporary ingestion file for document {}", documentId, exception);
                }
            }
        }
    }

    private List<ExtractedTextSegment> extractPdf(Path file) throws IOException {
        List<ExtractedTextSegment> segments = new ArrayList<>();
        try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                addSegment(segments, stripper.getText(pdf), page, null);
            }
        }
        return requireText(segments);
    }

    private List<ExtractedTextSegment> extractDocx(Path file) throws IOException, InvalidFormatException {
        List<ExtractedTextSegment> segments = new ArrayList<>();
        StringBuilder sectionText = new StringBuilder();
        String section = null;
        try (OPCPackage packageFile = OPCPackage.open(file.toFile());
             XWPFDocument wordDocument = new XWPFDocument(packageFile)) {
            for (XWPFParagraph paragraph : wordDocument.getParagraphs()) {
                String paragraphText = normalizer.normalize(paragraph.getText());
                if (paragraphText.isEmpty()) {
                    continue;
                }
                String style = paragraph.getStyle();
                if (isHeading(style)) {
                    addSegment(segments, sectionText.toString(), null, section);
                    sectionText.setLength(0);
                    section = paragraphText;
                    sectionText.append(paragraphText);
                } else {
                    if (!sectionText.isEmpty()) {
                        sectionText.append("\n\n");
                    }
                    sectionText.append(paragraphText);
                }
                if (sectionText.length() >= properties.segmentBufferSize()) {
                    addSegment(segments, sectionText.toString(), null, section);
                    sectionText.setLength(0);
                }
            }
        }
        addSegment(segments, sectionText.toString(), null, section);
        return requireText(segments);
    }

    private List<ExtractedTextSegment> extractText(Path file) throws IOException {
        List<ExtractedTextSegment> segments = new ArrayList<>();
        StringBuilder paragraphBuffer = new StringBuilder();
        StringBuilder segmentBuffer = new StringBuilder();
        var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try (BufferedReader reader = new BufferedReader(
                new java.io.InputStreamReader(Files.newInputStream(file), decoder))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String normalizedLine = normalizer.normalize(line);
                if (normalizedLine.isEmpty()) {
                    appendParagraph(segmentBuffer, paragraphBuffer);
                    if (segmentBuffer.length() >= properties.segmentBufferSize()) {
                        addSegment(segments, segmentBuffer.toString(), null, null);
                        segmentBuffer.setLength(0);
                    }
                } else {
                    if (!paragraphBuffer.isEmpty()) {
                        paragraphBuffer.append(' ');
                    }
                    paragraphBuffer.append(normalizedLine);
                }
            }
        }
        appendParagraph(segmentBuffer, paragraphBuffer);
        addSegment(segments, segmentBuffer.toString(), null, null);
        return requireText(segments);
    }

    private void appendParagraph(StringBuilder segment, StringBuilder paragraph) {
        if (paragraph.isEmpty()) {
            return;
        }
        if (!segment.isEmpty()) {
            segment.append("\n\n");
        }
        segment.append(paragraph);
        paragraph.setLength(0);
    }

    private void addSegment(
            List<ExtractedTextSegment> segments,
            String text,
            Integer pageNumber,
            String section) {
        String normalized = normalizer.normalize(text);
        if (!normalized.isEmpty()) {
            segments.add(new ExtractedTextSegment(normalized, pageNumber, section));
        }
    }

    private List<ExtractedTextSegment> requireText(List<ExtractedTextSegment> segments) {
        if (segments.isEmpty()) {
            throw new DocumentExtractionException("Document contains no extractable text", null);
        }
        return segments;
    }

    private boolean isHeading(String style) {
        if (style == null) {
            return false;
        }
        String normalized = style.toLowerCase(Locale.ROOT);
        return normalized.startsWith("heading") || normalized.equals("title");
    }

    private String extensionFor(String contentType) {
        return switch (contentType) {
            case "application/pdf" -> ".pdf";
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> ".docx";
            case "text/plain" -> ".txt";
            default -> ".document";
        };
    }
}
