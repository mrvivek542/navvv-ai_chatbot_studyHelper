package com.studymind.repository;

import com.studymind.model.StudyDocument;
import com.studymind.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface StudyDocumentRepository extends JpaRepository<StudyDocument, Long> {
    List<StudyDocument> findByUserOrderByCreatedAtDesc(User user);
    List<StudyDocument> findByOwnerIdOrderByCreatedAtDesc(String ownerId);
    Optional<StudyDocument> findTopByUserOrderByCreatedAtDesc(User user);
    Optional<StudyDocument> findTopByOwnerIdOrderByCreatedAtDesc(String ownerId);
    Optional<StudyDocument> findByIdAndUser(Long id, User user);
    Optional<StudyDocument> findByIdAndOwnerId(Long id, String ownerId);
}
