package dev.aliammar.procureagent.supplier;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SupplierDocumentTest {
    @Test void acceptsReadablePdf() throws Exception {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(bytes);
            assertDoesNotThrow(() -> SupplierService.validatePdf(bytes.toByteArray()));
        }
    }

    @Test void rejectsFakePdfHeader() {
        assertThrows(ResponseStatusException.class, () ->
                SupplierService.validatePdf("%PDF-fake".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }
}
