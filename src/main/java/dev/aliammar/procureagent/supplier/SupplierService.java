package dev.aliammar.procureagent.supplier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.io.IOException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.apache.pdfbox.Loader;

@Service
public class SupplierService {
    private final JdbcTemplate jdbc;

    public SupplierService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Supplier(UUID id, UUID organizationId, String legalName, String tradingName,
                           String contactEmail, String category, String countryCode,
                           String status, String riskStatus, long version) { }
    public record Document(UUID id, String documentType, String filename, LocalDate expiresOn,
                           boolean reviewed) { }

    @Transactional
    public Supplier create(UUID actor, UUID organization, String legalName, String tradingName,
                           String contactEmail, String category, String countryCode) {
        requireManager(actor, organization);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO suppliers(id,organization_id,legal_name,trading_name,contact_email,category,country_code,status)
                VALUES (?,?,?,?,?,?,?,'PENDING_REVIEW')
                """, id, organization, legalName.trim(), tradingName, contactEmail.trim().toLowerCase(),
                category.trim(), countryCode);
        audit(organization, actor, "SUPPLIER_CREATED", id);
        return get(actor, organization, id);
    }

    @Transactional(readOnly = true)
    public Supplier get(UUID actor, UUID organization, UUID id) {
        requireMember(actor, organization);
        var rows = jdbc.query("""
                SELECT id,organization_id,legal_name,trading_name,contact_email,category,country_code,
                       status,risk_status,version FROM suppliers WHERE organization_id=? AND id=?
                """, (rs, row) -> map(rs), organization, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found");
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public List<Supplier> list(UUID actor, UUID organization, int limit, int offset) {
        requireMember(actor, organization);
        if (limit < 1 || limit > 100 || offset < 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        return jdbc.query("""
                SELECT id,organization_id,legal_name,trading_name,contact_email,category,country_code,
                       status,risk_status,version FROM suppliers WHERE organization_id=?
                ORDER BY legal_name,id LIMIT ? OFFSET ?
                """, (rs, row) -> map(rs), organization, limit, offset);
    }

    @Transactional
    public Document uploadRegistration(UUID actor, UUID organization, UUID supplierId,
                                       String filename, byte[] bytes, LocalDate expiresOn) {
        requireManager(actor, organization);
        get(actor, organization, supplierId);
        validatePdf(bytes);
        if (expiresOn == null || !expiresOn.isAfter(LocalDate.now(java.time.ZoneOffset.UTC)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document must have a future expiry date");
        if (filename == null || filename.isBlank() || filename.length() > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid filename");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO supplier_documents(id,organization_id,supplier_id,document_type,filename,content_type,
                  content_sha256,content,expires_on) VALUES (?,?,?,'REGISTRATION',?,'application/pdf',?,?,?)
                """, id, organization, supplierId, filename, sha256(bytes), bytes, expiresOn);
        audit(organization, actor, "SUPPLIER_DOCUMENT_UPLOADED", id);
        return new Document(id, "REGISTRATION", filename, expiresOn, false);
    }

    @Transactional
    public Document reviewDocument(UUID actor, UUID organization, UUID supplierId, UUID documentId) {
        requireManager(actor, organization);
        int changed = jdbc.update("""
                UPDATE supplier_documents SET reviewed_at=now(),reviewer_id=?
                WHERE organization_id=? AND supplier_id=? AND id=? AND reviewed_at IS NULL AND expires_on>current_date
                """, actor, organization, supplierId, documentId);
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Document cannot be reviewed");
        audit(organization, actor, "SUPPLIER_DOCUMENT_REVIEWED", documentId);
        return document(actor, organization, supplierId, documentId);
    }

    @Transactional(readOnly = true)
    public Document document(UUID actor, UUID organization, UUID supplierId, UUID documentId) {
        requireDocumentReader(actor, organization);
        var rows = jdbc.query("""
                SELECT id,document_type,filename,expires_on,reviewed_at FROM supplier_documents
                WHERE organization_id=? AND supplier_id=? AND id=?
                """, (rs, row) -> new Document(rs.getObject("id", UUID.class), rs.getString("document_type"),
                rs.getString("filename"), rs.getObject("expires_on", LocalDate.class),
                rs.getTimestamp("reviewed_at") != null), organization, supplierId, documentId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public List<Document> documents(UUID actor, UUID organization, UUID supplierId) {
        requireDocumentReader(actor, organization);
        get(actor, organization, supplierId);
        return jdbc.query("""
                SELECT id,document_type,filename,expires_on,reviewed_at FROM supplier_documents
                WHERE organization_id=? AND supplier_id=? ORDER BY created_at DESC,id DESC
                """, (rs, row) -> new Document(rs.getObject("id", UUID.class), rs.getString("document_type"),
                rs.getString("filename"), rs.getObject("expires_on", LocalDate.class),
                rs.getTimestamp("reviewed_at") != null), organization, supplierId);
    }

    @Transactional
    public byte[] download(UUID actor, UUID organization, UUID supplierId, UUID documentId) {
        requireDocumentReader(actor, organization);
        var rows = jdbc.query("""
                SELECT content FROM supplier_documents WHERE organization_id=? AND supplier_id=? AND id=?
                """, (rs, row) -> rs.getBytes("content"), organization, supplierId, documentId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        audit(organization, actor, "SUPPLIER_DOCUMENT_DOWNLOADED", documentId);
        return rows.getFirst();
    }

    @Transactional
    public Supplier activate(UUID actor, UUID organization, UUID supplierId, String reason) {
        requireManager(actor, organization);
        Supplier supplier = get(actor, organization, supplierId);
        if (!List.of("PENDING_REVIEW", "SUSPENDED").contains(supplier.status()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier cannot be activated");
        Integer validDocuments = jdbc.queryForObject("""
                SELECT count(*) FROM supplier_documents WHERE organization_id=? AND supplier_id=?
                AND document_type='REGISTRATION' AND reviewed_at IS NOT NULL AND expires_on>current_date
                """, Integer.class, organization, supplierId);
        if (validDocuments == null || validDocuments == 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reviewed registration document required");
        transition(actor, organization, supplier, "ACTIVE", reason);
        return get(actor, organization, supplierId);
    }

    @Transactional
    public Supplier suspend(UUID actor, UUID organization, UUID supplierId, String reason) {
        requireManager(actor, organization);
        Supplier supplier = get(actor, organization, supplierId);
        if (!supplier.status().equals("ACTIVE"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active suppliers can be suspended");
        transition(actor, organization, supplier, "SUSPENDED", reason);
        return get(actor, organization, supplierId);
    }

    private void transition(UUID actor, UUID organization, Supplier supplier, String next, String reason) {
        if (reason == null || reason.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reason required");
        int changed = jdbc.update("""
                UPDATE suppliers SET status=?,version=version+1 WHERE organization_id=? AND id=? AND version=?
                """, next, organization, supplier.id(), supplier.version());
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier changed concurrently");
        jdbc.update("""
                INSERT INTO supplier_status_history(id,organization_id,supplier_id,actor_id,from_status,to_status,reason)
                VALUES (?,?,?,?,?,?,?)
                """, UUID.randomUUID(), organization, supplier.id(), actor, supplier.status(), next, reason);
        audit(organization, actor, "SUPPLIER_" + next, supplier.id());
    }

    private void requireManager(UUID actor, UUID organization) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM memberships WHERE user_id=? AND organization_id=? AND active=true
                AND role IN ('OWNER','PROCUREMENT_MANAGER')
                """, Integer.class, actor, organization);
        if (count == null || count == 0) throw new AccessDeniedException("Supplier management denied");
    }

    private void requireMember(UUID actor, UUID organization) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM memberships WHERE user_id=? AND organization_id=? AND active=true
                AND role != 'SUPPLIER'
                """, Integer.class, actor, organization);
        if (count == null || count == 0) throw new AccessDeniedException("Supplier access denied");
    }

    private void requireDocumentReader(UUID actor, UUID organization) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM memberships WHERE user_id=? AND organization_id=? AND active=true
                AND role IN ('OWNER','PROCUREMENT_MANAGER','AUDITOR')
                """, Integer.class, actor, organization);
        if (count == null || count == 0) throw new AccessDeniedException("Supplier document access denied");
    }

    private static Supplier map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Supplier(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                rs.getString("legal_name"), rs.getString("trading_name"), rs.getString("contact_email"),
                rs.getString("category"), rs.getString("country_code"), rs.getString("status"),
                rs.getString("risk_status"), rs.getLong("version"));
    }

    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("SHA-256 unavailable", exception); }
    }

    static void validatePdf(byte[] bytes) {
        if (bytes == null || bytes.length < 5 || bytes.length > 5_000_000 ||
                !new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A PDF up to 5 MB is required");
        try (var document = Loader.loadPDF(bytes)) {
            if (document.isEncrypted() || document.getNumberOfPages() < 1)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Readable PDF pages are required");
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid PDF", exception);
        }
    }

    private void audit(UUID organization, UUID actor, String action, UUID resource) {
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,?,?)",
                UUID.randomUUID(), organization, actor, action, "Supplier", resource);
    }
}
