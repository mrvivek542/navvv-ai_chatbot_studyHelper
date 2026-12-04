# StudyMind AI — Java-Powered Academic Study Assistant

[![Java 21](https://img.shields.io/badge/Java-21%20LTS-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.3.4-6DB33F?style=for-the-badge&logo=spring&logoColor=white)](https://spring.io/)
[![PostgreSQL](https://img.shields.io/badge/Database-PostgreSQL%2016-336791?style=for-the-badge&logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Flyway](https://img.shields.io/badge/Migrations-Flyway-CC0200?style=for-the-badge)](https://flywaydb.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg?style=for-the-badge)](LICENSE)

An interactive, full-stack AI study assistant and revision platform built in **Java 21**, **Spring Boot 3.3.4**, **PostgreSQL 16**, **Flyway**, and **Apache PDFBox**. Designed for students to upload course materials, converse with multi-turn RAG context, save summaries/quizzes/flashcards, and manage their personal study library on desktop and mobile.

---

## Implemented vs Planned Features

### Phase 1 — Implemented
- **PostgreSQL 16 + Flyway Migrations + Docker Compose**: Versioned schema (`V1__init_postgres_schema.sql`) with `spring.jpa.hibernate.ddl-auto=validate`, HikariCP pooling, and `docker-compose.yml`.
- **AI Academic Tutor & Persistent History**: Multi-turn conversations (`conversations`, `chat_messages`) linked to optional active study documents.
- **Document Upload & External File Storage**: PDF, TXT, and Excel (`.xlsx`/`.xls`) upload up to 5 MB with magic-byte validation; raw binaries are stored outside PostgreSQL on disk (`APP_STORAGE_DIR`) while metadata, SHA-256 checksums, and `storage_key` live in `study_documents`.
- **Context-Grounded RAG**: Pure-Java sliding-window chunking + TF-IDF keyword similarity with page-level citations (`[Source: <filename>, Page <pageNumber>]`).
- **Persisted Active Recall Tools & YouTube Notes**:
  - **Smart Summaries** and **YouTube Lecture Notes** saved to `study_notes`.
  - **5 MCQs with Explanations** parsed into normalized `quizzes` + `quiz_questions` tables.
  - **5 Active-Recall Flashcards** parsed into `flashcards`.
- **Responsive Saved Library UI**: Sidebar tab + mobile drawer + viewer modals to **list, open/activate/interactive-review, and delete** saved documents, notes, quizzes, and flashcards on desktop and mobile.
- **Note Export**: Export study notes to downloadable **PDF** and **Excel (.xlsx)**.
- **Student Authentication & Account Isolation**: Registration, login, BCrypt (12 rounds) password hashing, CSRF protection, rate limiting, and strict per-student ownership checks.

### Phase 2 — Planned (Design Only)
- **Strict User-Only Ownership Migration**: Enforce `user_id NOT NULL` across all study tables, drop legacy `owner_id` string prefixes, and add `last_login_at` + password reset tokens.
- **Subjects Organization**: `subjects` table (`id`, `user_id`, `name`, `course_code`, `color_hex`) with nullable `subject_id` foreign keys on documents, conversations, notes, quizzes, and flashcards.
- **Progress Tracking & Spaced Repetition**: `quiz_attempts`, `quiz_attempt_answers`, and `flashcard_reviews` tables for quiz scoring history, mastery analytics, and spaced-repetition scheduling.

---

## Database Design (PostgreSQL + Flyway)

### ER Diagram (Phase 1 Implemented + Phase 2 Planned)

```mermaid
erDiagram
    USERS ||--o{ CONVERSATIONS : owns
    USERS ||--o{ STUDY_DOCUMENTS : uploads
    USERS ||--o{ STUDY_NOTES : saves
    USERS ||--o{ QUIZZES : creates
    USERS ||--o{ FLASHCARDS : creates

    STUDY_DOCUMENTS ||--o{ CONVERSATIONS : "active context"
    STUDY_DOCUMENTS ||--o{ STUDY_NOTES : "source for"
    STUDY_DOCUMENTS ||--o{ QUIZZES : "source for"
    STUDY_DOCUMENTS ||--o{ FLASHCARDS : "source for"

    CONVERSATIONS ||--|{ CHAT_MESSAGES : contains
    QUIZZES ||--|{ QUIZ_QUESTIONS : contains

    USERS ||--o{ SUBJECTS : "Phase 2: organizes"
    SUBJECTS ||--o{ STUDY_DOCUMENTS : "Phase 2: tags"
    SUBJECTS ||--o{ STUDY_NOTES : "Phase 2: tags"
    SUBJECTS ||--o{ QUIZZES : "Phase 2: tags"
    SUBJECTS ||--o{ FLASHCARDS : "Phase 2: tags"
    USERS ||--o{ QUIZ_ATTEMPTS : "Phase 2: attempts"
    QUIZZES ||--o{ QUIZ_ATTEMPTS : "Phase 2: tracked in"
    QUIZ_ATTEMPTS ||--|{ QUIZ_ATTEMPT_ANSWERS : "Phase 2: answers"
    USERS ||--o{ FLASHCARD_REVIEWS : "Phase 2: reviews"
    FLASHCARDS ||--o{ FLASHCARD_REVIEWS : "Phase 2: spaced rep"
```

### Normalization Summary (1NF → 3NF)
- **1NF**: All columns hold atomic values; quiz questions (`quiz_questions`) and flashcards (`flashcards`) are modeled as normalized rows rather than nested blobs.
- **2NF**: Every table has a single-column surrogate identity primary key (`id`), eliminating partial key dependencies.
- **3NF**: Document attributes (`original_filename`, `file_type`, `storage_key`, `page_count`) live once in `study_documents` and are referenced via `document_id` (`ON DELETE SET NULL`), avoiding transitive duplication and preserving generated notes/quizzes if a source file is deleted.

---

## Getting Started (PostgreSQL + Docker Compose)

### 1. Prerequisites
- **Docker & Docker Compose** (for PostgreSQL 16 container)
- **Java JDK 21+** and **Apache Maven 3.9+** (if running outside Docker)
- A **Google Gemini API Key** from [Google AI Studio](https://aistudio.google.com/)

### 2. Configure Environment Variables
Copy `.env.example` to `.env` (never commit `.env`) and set strong passwords and your API key:

```powershell
Copy-Item .env.example .env
```

Key variables:
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_PORT`
- `DB_URL`, `DB_USER`, `DB_PASSWORD`
- `GEMINI_API_KEY`
- `APP_STORAGE_DIR` (external folder outside PostgreSQL for uploaded files, default `./storage/documents`)
- `APP_ADMIN_PASSWORD`, `APP_USER_PASSWORD` (optional; set only if you want initial seed accounts created on an empty database)

### 3. Run PostgreSQL & Application

**Option A — PostgreSQL in Docker + Local Maven Run (Recommended for Development):**
```powershell
docker compose up -d postgres
```
Export variables from `.env` (or set them in your terminal) and run:
```powershell
mvn spring-boot:run
```
Or on Windows:
```cmd
run.bat
```

**Option B — Full Docker Stack (PostgreSQL + App):**
```powershell
docker compose --profile full up --build -d
```

Flyway automatically runs `src/main/resources/db/migration/V1__init_postgres_schema.sql` on an empty database, and Hibernate validates every entity against the schema.

### 4. Access & Tests
- **Web Application:** [http://localhost:8080](http://localhost:8080)
- **Run Unit & Integration Tests** (uses `test`-scoped H2 in `MODE=PostgreSQL` with Flyway V1 + `ddl-auto=validate`):
```powershell
mvn test
```

---

## API Endpoints Summary

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/chat/send` | Send question and receive context-grounded AI reply |
| `GET` / `PATCH` / `DELETE` | `/api/chat/conversations...` | List, rename, read messages, and delete sessions |
| `POST` | `/api/documents/upload` | Upload PDF, TXT, or Excel file (stored externally + metadata in PostgreSQL) |
| `GET` / `DELETE` | `/api/documents/current`, `/clear` | Check or deactivate active RAG document |
| `GET` / `POST` / `DELETE` | `/api/library/documents...` | List, open metadata, activate, download, and delete saved documents |
| `GET` / `POST` / `DELETE` | `/api/library/notes...` | List, open, save custom notes, and delete study notes |
| `GET` / `DELETE` | `/api/library/quizzes...` | List, open interactive quiz questions, and delete quizzes |
| `GET` / `DELETE` | `/api/library/flashcards...` | List, open, and delete flashcards |
| `POST` | `/api/study/summary`, `/mcqs`, `/flashcards` | Generate and persist study aids from active document |
| `POST` | `/api/modern/youtube-summary` | Summarize YouTube lecture and persist as `study_notes` |
| `POST` | `/api/modern/export/pdf`, `/excel` | Export study notes as PDF or Excel (`.xlsx`) |

---

## License
This project is open-source and available under the [MIT License](LICENSE).
