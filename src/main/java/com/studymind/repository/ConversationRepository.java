package com.studymind.repository;

import com.studymind.model.Conversation;
import com.studymind.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA Repository for Conversation entity with strict User & Owner queries.
 */
@Repository
public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    List<Conversation> findAllByOrderByCreatedAtDesc();
    List<Conversation> findByUserOrderByCreatedAtDesc(User user);
    Optional<Conversation> findByIdAndUser(Long id, User user);
    void deleteByIdAndUser(Long id, User user);

    List<Conversation> findByOwnerIdOrderByCreatedAtDesc(String ownerId);
    Optional<Conversation> findByIdAndOwnerId(Long id, String ownerId);
    void deleteByIdAndOwnerId(Long id, String ownerId);
}
