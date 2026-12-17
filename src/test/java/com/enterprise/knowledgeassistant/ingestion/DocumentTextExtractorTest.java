package com.enterprise.knowledgeassistant.ingestion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import com.enterprise.knowledgeassistant.document.Document;
import com.enterprise.knowledgeassistant.document.DocumentStorage;
import com.enterprise.knowledgeassistant.user.User;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentTextExtractorTest {

    @TempDir
    Path tempDirectory;

    private DocumentStorage documentStorage;
    private DocumentTextExtractor extractor;

    @BeforeEach
    void setUp() {
        documentStorage = mock(DocumentStorage.class);
        extractor = new DocumentTextExtractor(
                documentStorage,
                new IngestionProperties(200, 30, 8, tempDirectory),
                new DocumentTextNormalizer());
    }

    @Test
    void extractsPdfTextAndPageMetadata() throws Exception {
        byte[] pdf = createPdf("Annual report details");
        mockStoredFile(pdf);

        var segments = extractor.extract(
                java.util.UUID.randomUUID(), "stored.pdf", "application/pdf");

        assertThat(segments).hasSize(1);
        assertThat(segments.getFirst().text()).contains("Annual report details");
        assertThat(segments.getFirst().pageNumber()).isEqualTo(1);
    }

    @Test
    void extractsDocxParagraphsAndHeadingSection() throws Exception {
        byte[] docx = createDocx();
        mockStoredFile(docx);

        var segments = extractor.extract(
                java.util.UUID.randomUUID(),
                "stored.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

        assertThat(segments).hasSize(1);
        assertThat(segments.getFirst().section()).isEqualTo("Policy");
        assertThat(segments.getFirst().text()).contains("Retain records for seven years");
    }

    @Test
    void extractsAndNormalizesTxtParagraphs() throws Exception {
        mockStoredFile("  First   paragraph.  \r\n\r\nSecond paragraph.\n".getBytes(StandardCharsets.UTF_8));

        var segments = extractor.extract(java.util.UUID.randomUUID(), "stored.txt", "text/plain");

        assertThat(segments).hasSize(1);
        assertThat(segments.getFirst().text()).isEqualTo("First paragraph.\n\nSecond paragraph.");
    }

    @Test
    void rejectsCorruptedAndTextlessFiles() throws Exception {
        mockStoredFile(new byte[] {1, 2, 3, 4});
        assertThatThrownBy(() -> extractor.extract(
                java.util.UUID.randomUUID(), "broken.pdf", "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class);

        mockStoredFile(new byte[] {1, 2, 3, 4});
        assertThatThrownBy(() -> extractor.extract(
                java.util.UUID.randomUUID(),
                "broken.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .isInstanceOf(DocumentExtractionException.class);

        mockStoredFile(createBlankPdf());
        assertThatThrownBy(() -> extractor.extract(
                java.util.UUID.randomUUID(), "blank.pdf", "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class)
                .hasMessage("Document contains no extractable text");

        mockStoredFile(new byte[0]);
        assertThatThrownBy(() -> extractor.extract(
                java.util.UUID.randomUUID(), "empty.txt", "text/plain"))
                .isInstanceOf(DocumentExtractionException.class)
                .hasMessage("Document contains no extractable text");
    }

    private void mockStoredFile(byte[] bytes) throws Exception {
        when(documentStorage.open(anyString()))
                .thenAnswer(invocation -> new ByteArrayInputStream(bytes));
    }

    private byte[] createPdf(String text) throws Exception {
        try (PDDocument pdf = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            try (PDPageContentStream content = new PDPageContentStream(pdf, pdf.getPage(0))) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(30, 700);
                content.showText(text);
                content.endText();
            }
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private byte[] createBlankPdf() throws Exception {
        try (PDDocument pdf = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private byte[] createDocx() throws Exception {
        try (XWPFDocument word = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var heading = word.createParagraph();
            heading.setStyle("Heading1");
            heading.createRun().setText("Policy");
            word.createParagraph().createRun().setText("Retain records for seven years.");
            word.write(output);
            return output.toByteArray();
        }
    }
}
