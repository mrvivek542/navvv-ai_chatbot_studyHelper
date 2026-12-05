package com.studymind.service;

import com.studymind.model.*;
import com.studymind.repository.StudyDocumentRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * DocumentIngestionService handles upload validation, magic-byte inspection,
 * external file persistence (outside PostgreSQL), metadata persistence,
 * text extraction, and strict per-user document isolation.
 */
@Service
public class DocumentIngestionService {

    private static final Logger logger = LoggerFactory.getLogger(DocumentIngestionService.class);
    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024; // 5 MB
    private static final int MAX_CACHED_USERS = 500;

    private final FileStorageService fileStorageService;
    private final StudyDocumentRepository studyDocumentRepository;

    // Per-owner bounded LRU cache of the currently active extracted document & its DB ID
    private final Map<String, ActiveDocumentEntry> activeDocuments = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ActiveDocumentEntry> eldest) {
                    return size() > MAX_CACHED_USERS;
                }
            }
    );
    private final Set<String> explicitlyClearedOwners = Collections.newSetFromMap(
            Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > MAX_CACHED_USERS;
                }
            })
    );

    public DocumentIngestionService(FileStorageService fileStorageService,
                                    StudyDocumentRepository studyDocumentRepository) {
        this.fileStorageService = fileStorageService;
        this.studyDocumentRepository = studyDocumentRepository;
    }

    public ExtractedDocument getCurrentDocument(String ownerId) {
        ActiveDocumentEntry entry = getCurrentEntry(ownerId, null);
        return entry != null ? entry.extractedDocument() : null;
    }

    public StudyDocument getCurrentDocumentEntity(User user, String ownerId) {
        ActiveDocumentEntry entry = getCurrentEntry(ownerId, user);
        if (entry == null || entry.documentId() == null) {
            return null;
        }
        return studyDocumentRepository.findById(entry.documentId()).orElse(null);
    }

    public Long getCurrentDocumentId(String ownerId) {
        ActiveDocumentEntry entry = activeDocuments.get(ownerId);
        return entry != null ? entry.documentId() : null;
    }

    private ActiveDocumentEntry getCurrentEntry(String ownerId, User user) {
        if (ownerId == null || ownerId.isBlank()) {
            return null;
        }
        ActiveDocumentEntry cached = activeDocuments.get(ownerId);
        if (cached != null) {
            return cached;
        }
        if (explicitlyClearedOwners.contains(ownerId)) {
            return null;
        }

        // Lazy restore after server restart from persisted metadata + external storage
        Optional<StudyDocument> latestOpt = (user != null)
                ? studyDocumentRepository.findTopByUserOrderByCreatedAtDesc(user)
                : studyDocumentRepository.findTopByOwnerIdOrderByCreatedAtDesc(ownerId);

        if (latestOpt.isPresent()) {
            StudyDocument docEntity = latestOpt.get();
            try {
                ExtractedDocument extracted = extractFromEntity(docEntity);
                ActiveDocumentEntry restored = new ActiveDocumentEntry(docEntity.getId(), extracted);
                putCache(ownerId, restored);
                return restored;
            } catch (Exception ex) {
                logger.warn("Could not restore document id={} from external storage: {}", docEntity.getId(), ex.getMessage());
            }
        }
        return null;
    }

    public ExtractedDocument getCurrentDocument() {
        return getCurrentDocument("guest:default");
    }

    public void clearCurrentDocument(String ownerId) {
        if (ownerId != null) {
            activeDocuments.remove(ownerId);
            explicitlyClearedOwners.add(ownerId);
        }
    }

    public void clearCurrentDocument() {
        clearCurrentDocument("guest:default");
    }

    public ExtractedDocument processUploadedFile(MultipartFile file) throws Exception {
        return processUploadedFile(file, "guest:default", null);
    }

    public ExtractedDocument processUploadedFile(MultipartFile file, String ownerId) throws Exception {
        return processUploadedFile(file, ownerId, null);
    }

    @Transactional
    public ExtractedDocument processUploadedFile(MultipartFile file, String ownerId, User user) throws Exception {
        String effectiveOwner = (user != null)
                ? "user:" + user.getUsername()
                : ((ownerId == null || ownerId.trim().isEmpty()) ? "guest:default" : ownerId.trim());

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a non-empty file to upload.");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File size exceeds 5 MB limit. Please upload a smaller study file.");
        }

        String originalFilename = com.studymind.security.InputSanitizer.sanitizeFilename(file.getOriginalFilename());
        String lowerName = originalFilename.toLowerCase();

        byte[] fileBytes = file.getBytes();
        validateFileMagicBytes(fileBytes, lowerName);

        ExtractedDocument doc = extractDocumentByExtension(fileBytes, originalFilename, lowerName);
        if (doc.getTotalWords() == 0) {
            throw new IllegalArgumentException("The uploaded file does not contain readable text (e.g. scanned image-only PDF).");
        }

        // Persist raw binary outside PostgreSQL via FileStorageService
        FileStorageService.StoredFile stored = fileStorageService.store(fileBytes, doc.getFileType());

        StudyDocument entity = new StudyDocument();
        entity.setUser(user);
        entity.setOwnerId(effectiveOwner);
        entity.setOriginalFilename(originalFilename);
        entity.setContentType(resolveContentType(doc.getFileType(), file.getContentType()));
        entity.setFileType(doc.getFileType());
        entity.setFileSizeBytes(fileBytes.length);
        entity.setStorageKey(stored.storageKey());
        entity.setSha256Checksum(stored.sha256Checksum());
        entity.setPageCount(doc.getTotalPages());
        entity.setWordCount(doc.getTotalWords());

        StudyDocument saved = studyDocumentRepository.save(entity);

        explicitlyClearedOwners.remove(effectiveOwner);
        putCache(effectiveOwner, new ActiveDocumentEntry(saved.getId(), doc));

        logger.info("Persisted document id={} ({} pages, {} words) externally at key={} for owner={}",
                saved.getId(), doc.getTotalPages(), doc.getTotalWords(), stored.storageKey(), effectiveOwner);
        return doc;
    }

    /**
     * Loads a previously saved document from external disk storage and activates it for RAG chat.
     */
    @Transactional(readOnly = true)
    public ExtractedDocument activateDocument(StudyDocument docEntity, String effectiveOwner) throws Exception {
        ExtractedDocument extracted = extractFromEntity(docEntity);
        explicitlyClearedOwners.remove(effectiveOwner);
        putCache(effectiveOwner, new ActiveDocumentEntry(docEntity.getId(), extracted));
        return extracted;
    }

    public ExtractedDocument extractFromEntity(StudyDocument docEntity) throws Exception {
        byte[] fileBytes = fileStorageService.load(docEntity.getStorageKey());
        String lowerName = docEntity.getOriginalFilename().toLowerCase();
        if (!lowerName.endsWith("." + docEntity.getFileType())) {
            lowerName = docEntity.getOriginalFilename() + "." + docEntity.getFileType();
        }
        return extractDocumentByExtension(fileBytes, docEntity.getOriginalFilename(), lowerName);
    }

    public void evictIfActive(String ownerId, Long documentId) {
        if (ownerId == null || documentId == null) return;
        ActiveDocumentEntry entry = activeDocuments.get(ownerId);
        if (entry != null && documentId.equals(entry.documentId())) {
            activeDocuments.remove(ownerId);
            explicitlyClearedOwners.add(ownerId);
        }
    }

    private void putCache(String ownerId, ActiveDocumentEntry entry) {
        activeDocuments.put(ownerId, entry);
    }

    private ExtractedDocument extractDocumentByExtension(byte[] fileBytes, String originalFilename, String lowerName) throws Exception {
        if (lowerName.endsWith(".pdf")) {
            return extractPdfText(fileBytes, originalFilename);
        } else if (lowerName.endsWith(".txt")) {
            return extractTxtText(fileBytes, originalFilename);
        } else if (lowerName.endsWith(".xlsx")) {
            return extractExcelText(fileBytes, originalFilename, "xlsx");
        } else if (lowerName.endsWith(".xls")) {
            return extractExcelText(fileBytes, originalFilename, "xls");
        }
        throw new IllegalArgumentException("Unsupported file type. Only PDF, TXT, and Excel (XLSX, XLS) study files are supported.");
    }

    private String resolveContentType(String fileType, String providedContentType) {
        if (providedContentType != null && !providedContentType.isBlank() && providedContentType.length() <= 100) {
            return providedContentType;
        }
        if ("pdf".equals(fileType)) return "application/pdf";
        if ("xlsx".equals(fileType)) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        if ("xls".equals(fileType)) return "application/vnd.ms-excel";
        return "text/plain";
    }

    private void validateFileMagicBytes(byte[] bytes, String lowerName) {
        if (bytes == null || bytes.length < 4) {
            throw new IllegalArgumentException("Invalid or empty file content.");
        }
        if (bytes[0] == 'M' && bytes[1] == 'Z') {
            throw new IllegalArgumentException("Executable binary files (PE/EXE) are strictly forbidden.");
        }
        if (bytes[0] == 0x7F && bytes[1] == 'E' && bytes[2] == 'L' && bytes[3] == 'F') {
            throw new IllegalArgumentException("Executable binary files (ELF) are strictly forbidden.");
        }
        if (lowerName.endsWith(".pdf")) {
            if (bytes.length < 5 || bytes[0] != 0x25 || bytes[1] != 0x50 || bytes[2] != 0x44 || bytes[3] != 0x46) {
                throw new IllegalArgumentException("File content does not match a valid PDF format.");
            }
        } else if (lowerName.endsWith(".xlsx")) {
            if (bytes[0] != 0x50 || bytes[1] != 0x4B) {
                throw new IllegalArgumentException("File content does not match a valid Excel (XLSX) archive format.");
            }
        } else if (lowerName.endsWith(".xls")) {
            if (bytes.length < 8
                    || bytes[0] != (byte) 0xD0 || bytes[1] != (byte) 0xCF
                    || bytes[2] != (byte) 0x11 || bytes[3] != (byte) 0xE0
                    || bytes[4] != (byte) 0xA1 || bytes[5] != (byte) 0xB1
                    || bytes[6] != (byte) 0x1A || bytes[7] != (byte) 0xE1) {
                throw new IllegalArgumentException("File content does not match a valid Excel (XLS) workbook format.");
            }
        }
    }

    private ExtractedDocument extractPdfText(byte[] bytes, String filename) throws Exception {
        ExtractedDocument doc = new ExtractedDocument(filename, "pdf", bytes.length);
        try (PDDocument pdfDocument = Loader.loadPDF(bytes)) {
            int numberOfPages = pdfDocument.getNumberOfPages();
            if (numberOfPages > 200) {
                throw new IllegalArgumentException("Document contains " + numberOfPages + " pages, exceeding the 200-page limit.");
            }
            PDFTextStripper textStripper = new PDFTextStripper();
            for (int page = 1; page <= numberOfPages; page++) {
                textStripper.setStartPage(page);
                textStripper.setEndPage(page);
                String pageText = textStripper.getText(pdfDocument).trim();
                doc.addPage(new ExtractedPage(page, pageText));
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Error reading PDF with Apache PDFBox: {}", e.getMessage());
            throw new IllegalArgumentException("Could not parse the PDF file. The file may be corrupted or password-protected.");
        }
        return doc;
    }

    private ExtractedDocument extractTxtText(byte[] bytes, String filename) {
        ExtractedDocument doc = new ExtractedDocument(filename, "txt", bytes.length);
        String content = new String(bytes, StandardCharsets.UTF_8);
        doc.addPage(new ExtractedPage(1, content.trim()));
        return doc;
    }

    private ExtractedDocument extractExcelText(byte[] bytes, String filename, String fileType) throws Exception {
        ExtractedDocument doc = new ExtractedDocument(filename, fileType, bytes.length);
        try (java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(bytes);
             org.apache.poi.ss.usermodel.Workbook workbook = org.apache.poi.ss.usermodel.WorkbookFactory.create(bais)) {
            int numberOfSheets = workbook.getNumberOfSheets();
            if (numberOfSheets > 30) {
                throw new IllegalArgumentException("Spreadsheet contains too many sheets (maximum 30 sheets allowed).");
            }
            org.apache.poi.ss.usermodel.DataFormatter formatter = new org.apache.poi.ss.usermodel.DataFormatter();
            for (int s = 0; s < numberOfSheets; s++) {
                org.apache.poi.ss.usermodel.Sheet sheet = workbook.getSheetAt(s);
                StringBuilder sheetText = new StringBuilder();
                sheetText.append("Sheet: ").append(sheet.getSheetName()).append("\n");
                int rowCount = 0;
                for (org.apache.poi.ss.usermodel.Row row : sheet) {
                    if (++rowCount > 1000) break;
                    List<String> rowValues = new ArrayList<>();
                    for (org.apache.poi.ss.usermodel.Cell cell : row) {
                        String cellVal = formatter.formatCellValue(cell).trim();
                        if (!cellVal.isEmpty()) {
                            rowValues.add(cellVal);
                        }
                    }
                    if (!rowValues.isEmpty()) {
                        sheetText.append(String.join(" | ", rowValues)).append("\n");
                    }
                }
                doc.addPage(new ExtractedPage(s + 1, sheetText.toString().trim()));
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Error reading Excel file with Apache POI: {}", e.getMessage());
            throw new IllegalArgumentException("Could not parse Excel spreadsheet. File may be corrupted or encrypted.");
        }
        return doc;
    }

    private record ActiveDocumentEntry(Long documentId, ExtractedDocument extractedDocument) {
    }
}
