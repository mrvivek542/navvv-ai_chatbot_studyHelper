package com.studymind.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * FileStorageService stores uploaded binary files outside the PostgreSQL database
 * on the local filesystem (or mounted Docker volume) using opaque UUID storage keys.
 */
@Service
public class FileStorageService {

    private static final Logger logger = LoggerFactory.getLogger(FileStorageService.class);

    private final Path storageRoot;

    public FileStorageService(@Value("${app.storage.dir:./storage/documents}") String storageDir) {
        this.storageRoot = Paths.get(storageDir).toAbsolutePath().normalize();
    }

    /**
     * Stores raw file bytes outside the database and returns the generated storage metadata.
     */
    public StoredFile store(byte[] content, String fileType) throws IOException {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("Cannot store empty file content.");
        }

        Files.createDirectories(storageRoot);

        String safeExtension = normalizeExtension(fileType);
        String storageKey = UUID.randomUUID() + "." + safeExtension;
        Path targetPath = resolveSafePath(storageKey);

        Files.write(targetPath, content);
        String checksum = computeSha256(content);
        logger.debug("Stored external file at key={} ({} bytes)", storageKey, content.length);
        return new StoredFile(storageKey, checksum);
    }

    /**
     * Reads raw bytes for a previously stored file key.
     */
    public byte[] load(String storageKey) throws IOException {
        Path path = resolveSafePath(storageKey);
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            throw new IOException("Stored study document file not found for key: " + storageKey);
        }
        return Files.readAllBytes(path);
    }

    /**
     * Safely deletes a stored file if it exists on disk.
     */
    public void deleteIfExists(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            Path path = resolveSafePath(storageKey);
            Files.deleteIfExists(path);
        } catch (Exception ex) {
            logger.warn("Could not delete stored file for key={}: {}", storageKey, ex.getMessage());
        }
    }

    public boolean exists(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return false;
        }
        try {
            return Files.isRegularFile(resolveSafePath(storageKey));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private Path resolveSafePath(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.contains("..") || storageKey.contains("/") || storageKey.contains("\\")) {
            throw new IllegalArgumentException("Invalid storage key.");
        }
        Path resolved = storageRoot.resolve(storageKey).normalize();
        if (!resolved.startsWith(storageRoot)) {
            throw new IllegalArgumentException("Storage path traversal attempt blocked.");
        }
        return resolved;
    }

    private String normalizeExtension(String fileType) {
        if ("pdf".equalsIgnoreCase(fileType)) return "pdf";
        if ("xlsx".equalsIgnoreCase(fileType)) return "xlsx";
        if ("xls".equalsIgnoreCase(fileType)) return "xls";
        return "txt";
    }

    private String computeSha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content);
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    public record StoredFile(String storageKey, String sha256Checksum) {
    }
}
