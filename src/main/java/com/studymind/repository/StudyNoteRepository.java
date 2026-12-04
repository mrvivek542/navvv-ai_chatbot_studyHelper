package com.studymind.repository;

import com.studymind.model.StudyNote;
import com.studymind.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface StudyNoteRepository extends JpaRepository<StudyNote, Long> {
    List<StudyNote> findByUserOrderByCreatedAtDesc(User user);
    List<StudyNote> findByOwnerIdOrderByCreatedAtDesc(String ownerId);
    Optional<StudyNote> findByIdAndUser(Long id, User user);
    Optional<StudyNote> findByIdAndOwnerId(Long id, String ownerId);
}
