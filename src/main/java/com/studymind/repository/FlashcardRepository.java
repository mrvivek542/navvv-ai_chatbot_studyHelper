package com.studymind.repository;

import com.studymind.model.Flashcard;
import com.studymind.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FlashcardRepository extends JpaRepository<Flashcard, Long> {
    List<Flashcard> findByUserOrderByCreatedAtDescCardOrderAsc(User user);
    List<Flashcard> findByOwnerIdOrderByCreatedAtDescCardOrderAsc(String ownerId);
    Optional<Flashcard> findByIdAndUser(Long id, User user);
    Optional<Flashcard> findByIdAndOwnerId(Long id, String ownerId);
}
