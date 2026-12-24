package com.ram.los.service;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.DocRequirement;
import com.ram.los.config.LosProperties.DocumentsConfig;
import com.ram.los.dto.DocumentChecklist;
import com.ram.los.dto.DocumentItem;
import com.ram.los.entity.Application;
import com.ram.los.entity.ApplicationDocument;
import com.ram.los.entity.DocumentFile;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.DocStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.Role;
import com.ram.los.exception.BadRequestException;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationDocumentRepository;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.DocumentFileRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    private static final long MAX_BYTES = 5L * 1024 * 1024;

    private final ApplicationRepository appRepo;
    private final ApplicationDocumentRepository docRepo;
    private final DocumentFileRepository fileRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final RuleEngine ruleEngine;

    public record FileDownload(String fileName, String contentType, byte[] content) {}

    // ================= queries =================

    @Transactional(readOnly = true)
    public DocumentChecklist checklist(Long appId, CurrentUser user) {
        return buildChecklist(scoped(appId, user));
    }

    @Transactional(readOnly = true)
    public FileDownload download(Long docId, CurrentUser user) {
        ApplicationDocument doc = findDoc(docId, user);
        DocumentFile file = fileRepo.findById(docId)
                .orElseThrow(() -> new NotFoundException("File for document " + docId + " not found"));
        return new FileDownload(doc.getFileName(), doc.getContentType(), file.getContent());
    }

    /** Required documents for this application, after applying each requirement's condition. */
    public List<DocRequirement> requiredFor(Application app) {
        DocumentsConfig d = config(app).documents();
        if (d == null || d.required() == null) return List.of();
        return d.required().stream()
                .filter(r -> r.when() == null
                        || ruleEngine.matches(app, r.when().field(), r.when().op(), r.when().value()))
                .toList();
    }

    // ================= commands =================

    @Transactional
    public DocumentItem upload(Long appId, String type, MultipartFile file, CurrentUser user) {
        Application app = scoped(appId, user);
        DocumentsConfig d = requireDocsConfig(app);
        if (user.role() != Role.SALES) throw new ForbiddenActionException("Only SALES can upload documents");
        requireActive(app);

        List<String> order = stageOrder(app);
        int cur = order.indexOf(app.getCurrentStage());
        if (cur < order.indexOf(d.uploadStage()) || cur > order.indexOf(d.collectStageOrUpload()))
            throw new WorkflowException("Documents can be uploaded from " + d.uploadStage()
                    + " to " + d.collectStageOrUpload());

        DocRequirement req = requiredFor(app).stream()
                .filter(r -> r.type().equals(type)).findFirst()
                .orElseThrow(() -> new BadRequestException("'" + type + "' is not a required document for this application"));

        byte[] bytes = readAndValidate(file);
        String contentType = detectType(bytes);

        ApplicationDocument doc = docRepo.findByApplicationIdAndDocType(appId, type)
                .orElseGet(ApplicationDocument::new);
        if (doc.getStatus() == DocStatus.VERIFIED)
            throw new WorkflowException(req.label() + " is already verified");

        doc.setApplicationId(appId);
        doc.setDocType(type);
        doc.setFileName(cleanFileName(file.getOriginalFilename(), type, contentType));
        doc.setContentType(contentType);
        doc.setSizeBytes((long) bytes.length);
        doc.setSha256(sha256(bytes));
        doc.setStatus(DocStatus.UPLOADED);
        doc.setRejectionReason(null);
        doc.setUploadedBy(user.actor());
        doc.setUploadedAt(LocalDateTime.now());
        doc.setReviewedBy(null);
        doc.setReviewedAt(null);
        doc = docRepo.save(doc);

        DocumentFile f = fileRepo.findById(doc.getId()).orElseGet(DocumentFile::new);
        f.setDocumentId(doc.getId());
        f.setContent(bytes);
        fileRepo.save(f);

        record(app, HistoryAction.DOC_UPLOADED, req.label(), user);
        log.info("Document {} uploaded for application {} by {} ({} bytes)", type, appId, user.username(), bytes.length);
        return DocumentItem.of(req, doc);
    }

    /** The application a document belongs to. */
    @Transactional(readOnly = true)
    public Long applicationOf(Long docId, CurrentUser user) {
        return findDoc(docId, user).getApplicationId();
    }

    @Transactional
    public DocumentItem verify(Long docId, CurrentUser user) {
        ApplicationDocument doc = findDoc(docId, user);
        Application app = reviewable(doc, user);

        doc.setStatus(DocStatus.VERIFIED);
        doc.setRejectionReason(null);
        doc.setReviewedBy(user.actor());
        doc.setReviewedAt(LocalDateTime.now());
        docRepo.save(doc);

        DocRequirement req = requirement(app, doc.getDocType());
        record(app, HistoryAction.DOC_VERIFIED, req.label(), user);
        return DocumentItem.of(req, doc);
    }

    @Transactional
    public DocumentItem reject(Long docId, String reason, CurrentUser user) {
        ApplicationDocument doc = findDoc(docId, user);
        Application app = reviewable(doc, user);

        doc.setStatus(DocStatus.REJECTED);
        doc.setRejectionReason(reason.trim());
        doc.setReviewedBy(user.actor());
        doc.setReviewedAt(LocalDateTime.now());
        docRepo.save(doc);

        DocRequirement req = requirement(app, doc.getDocType());
        record(app, HistoryAction.DOC_REJECTED, truncate(req.label() + ": " + reason.trim(), 500), user);
        return DocumentItem.of(req, doc);
    }

    // ================= gates (called by the workflow) =================

    /** Blocks leaving the collect or verify stage until documents are complete. */
    public void checkBeforeLeaving(Application app, String currentStage) {
        DocumentsConfig d = config(app).documents();
        if (d == null) return;
        List<DocumentItem> items = buildChecklist(app).items();

        if (currentStage.equals(d.collectStageOrUpload())) {
            List<String> missing = items.stream()
                    .filter(i -> i.status() == DocStatus.MISSING || i.status() == DocStatus.REJECTED)
                    .map(DocumentItem::label).toList();
            if (!missing.isEmpty())
                throw new WorkflowException("Upload required documents first: " + missing);
        }
        if (currentStage.equals(d.verifyStage())) {
            List<String> pending = items.stream()
                    .filter(i -> i.status() != DocStatus.VERIFIED)
                    .map(DocumentItem::label).toList();
            if (!pending.isEmpty())
                throw new WorkflowException("All documents must be verified first. Pending: " + pending);
        }
    }

    // ================= helpers =================

    private DocumentChecklist buildChecklist(Application app) {
        DocumentsConfig d = config(app).documents();
        Map<String, ApplicationDocument> byType = docRepo.findByApplicationId(app.getId()).stream()
                .collect(Collectors.toMap(ApplicationDocument::getDocType, Function.identity()));
        List<DocumentItem> items = requiredFor(app).stream()
                .map(r -> DocumentItem.of(r, byType.get(r.type()))).toList();

        int uploaded = (int) items.stream()
                .filter(i -> i.status() == DocStatus.UPLOADED || i.status() == DocStatus.VERIFIED).count();
        int verified = (int) items.stream().filter(i -> i.status() == DocStatus.VERIFIED).count();

        return new DocumentChecklist(
                d == null ? null : d.uploadStage(),
                d == null ? null : d.collectStageOrUpload(),
                d == null ? null : d.verifyStage(),
                items.size(), uploaded, verified, items);
    }

    /** Common checks for verify / reject. */
    private Application reviewable(ApplicationDocument doc, CurrentUser user) {
        Application app = scoped(doc.getApplicationId(), user);
        DocumentsConfig d = requireDocsConfig(app);
        if (user.role() != Role.CREDIT) throw new ForbiddenActionException("Only CREDIT can review documents");
        requireActive(app);
        if (!app.getCurrentStage().equals(d.verifyStage()))
            throw new WorkflowException("Documents are reviewed at " + d.verifyStage());
        if (doc.getStatus() != DocStatus.UPLOADED)
            throw new WorkflowException("Only uploaded documents can be reviewed (this one is " + doc.getStatus() + ")");
        return app;
    }

    private byte[] readAndValidate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BadRequestException("File is empty");
        if (file.getSize() > MAX_BYTES) throw new BadRequestException("Files must be 5 MB or smaller");
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new BadRequestException("Could not read the uploaded file");
        }
    }

    /** Detects the real type from the file's first bytes, never trusting the name or browser header. */
    private String detectType(byte[] b) {
        if (b.length >= 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return "application/pdf";
        if (b.length >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        throw new BadRequestException("Only PDF, JPEG or PNG files are accepted");
    }

    private String cleanFileName(String original, String type, String contentType) {
        String name = original == null ? "" : original.replace("\\", "/");
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (name.isEmpty()) {
            String ext = switch (contentType) {
                case "application/pdf" -> ".pdf";
                case "image/png" -> ".png";
                default -> ".jpg";
            };
            name = type.toLowerCase() + ext;
        }
        return truncate(name, 255);
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private ApplicationDocument findDoc(Long docId, CurrentUser user) {
        ApplicationDocument doc = docRepo.findById(docId)
                .orElseThrow(() -> new NotFoundException("Document " + docId + " not found"));
        scoped(doc.getApplicationId(), user);   // enforces client scope
        return doc;
    }

    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId)
                .filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private ClientConfig config(Application app) {
        return props.clients().get(app.getClientId().toLowerCase());
    }

    private List<String> stageOrder(Application app) {
        return config(app).stages().stream().map(LosProperties.StageConfig::name).toList();
    }

    private DocumentsConfig requireDocsConfig(Application app) {
        DocumentsConfig d = config(app).documents();
        if (d == null) throw new WorkflowException("Documents are not configured for " + app.getClientId());
        return d;
    }

    private DocRequirement requirement(Application app, String type) {
        return config(app).documents().required().stream()
                .filter(r -> r.type().equals(type)).findFirst()
                .orElse(new DocRequirement(type, type, null));
    }

    private void requireActive(Application app) {
        if (app.getStatus() != AppStatus.ACTIVE)
            throw new WorkflowException("Application is " + app.getStatus());
    }

    private void record(Application app, HistoryAction action, String reason, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setFromStage(null);
        h.setToStage(app.getCurrentStage());
        h.setAction(action);
        h.setReason(reason);
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}