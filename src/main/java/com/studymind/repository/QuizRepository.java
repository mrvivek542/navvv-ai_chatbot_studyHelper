package com.studymind.repository;

import com.studymind.model.Quiz;
import com.studymind.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuizRepository extends JpaRepository<Quiz, Long> {
    List<Quiz> findByUserOrderByCreatedAtDesc(User user);
    List<Quiz> findByOwnerIdOrderByCreatedAtDesc(String ownerId);

    @EntityGraph(attributePaths = {"questions"})
    Optional<Quiz> findByIdAndUser(Long id, User user);

    @EntityGraph(attributePaths = {"questions"})
    Optional<Quiz> findByIdAndOwnerId(Long id, String ownerId);
}
