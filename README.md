# StudyMind AI — Java-Powered Academic Study Assistant

[![Java 21](https://img.shields.io/badge/Java-21%20LTS-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.3.4-6DB33F?style=for-the-badge&logo=spring&logoColor=white)](https://spring.io/)
[![PostgreSQL](https://img.shields.io/badge/Database-PostgreSQL%2016-336791?style=for-the-badge&logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Flyway](https://img.shields.io/badge/Migrations-Flyway-CC0200?style=for-the-badge)](https://flywaydb.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg?style=for-the-badge)](LICENSE)

An interactive, full-stack AI study assistant and revision platform built in **Java 21**, **Spring Boot 3.3.4**, **PostgreSQL 16**, **Flyway**, **Apache PDFBox 3.0.3**, and **Apache POI 5.3.0**. Designed for students to upload course materials, converse with multi-turn RAG context, persist summaries/quizzes/flashcards, and manage their personal study library across desktop (`1366px`), tablet (`768px`), and mobile (`360px`) viewports.

---

## Implemented vs Planned Features

### Phase 1 — Implemented
- **PostgreSQL 16 + Flyway Migrations + Docker Compose**: Versioned schema (`V1__init_postgres_schema.sql`, `V2__allow_xls_file_type.sql`) with `spring.jpa.hibernate.ddl-auto=validate`, HikariCP pooling, and `docker-compose.yml`.
- **AI Academic Tutor & Persistent History**: Multi-turn conversations (`conversations`, `chat_messages`) linked to optional active study documents.
- **Document Upload & External File Storage**: PDF, TXT, and Excel (`.xlsx` / `.xls`) uploads up to 5 MB with magic-byte validation (`%PDF`, `PK` ZIP for `.xlsx`, OLE2 `D0 CF 11 E0` for `.xls`); raw binaries are stored outside PostgreSQL on disk (`APP_STORAGE_DIR`) while metadata, SHA-256 checksums, and `storage_key` live in `study_documents`.
- **Context-Grounded RAG**: Pure-Java sliding-window chunking (`TextChunkingService`) + TF-IDF keyword similarity (`KeywordSimilaritySearchService`) with page-level citations (`[Source: <filename>, Page <pageNumber>]`).
- **Persisted Active Recall Tools & YouTube Notes**:
  - **Smart Summaries** and **YouTube Lecture Notes** saved to `study_notes`.
  - **5 MCQs with Explanations** parsed into normalized `quizzes` + `quiz_questions` tables.
  - **5 Active-Recall Flashcards** parsed into `flashcards`.
- **Responsive Saved Library UI**: Sidebar tabs + mobile drawer + viewer modals tested at `360px`, `768px`, and `1366px` to **list, open/activate/interactive-review, download, and delete** saved documents, notes, quizzes, and flashcards.
- **Note Export**: Export study notes to downloadable **PDF** and **Excel (.xlsx)** with formula-injection sanitization.
- **Student Authentication & Account Isolation**: Registration, login, BCrypt (12 rounds) password hashing, Cookie CSRF (`X-XSRF-TOKEN`), `401` JSON entry point on `/api/**`, rate limiting (`120` general / `30` AI req/min), and strict per-student ownership checks.

### Phase 2 — Planned (Design Only)
- **Strict User-Only Ownership Migration**: Enforce `user_id NOT NULL` across all study tables, drop transitional `owner_id` string prefixes, and add `last_login_at` + password reset tokens.
- **Subjects Organization**: `subjects` table (`id`, `user_id`, `name`, `course_code`, `color_hex`) with nullable `subject_id` foreign keys on documents, conversations, notes, quizzes, and flashcards.
- **Progress Tracking & Spaced Repetition**: `quiz_attempts`, `quiz_attempt_answers`, and `flashcard_reviews` tables for quiz scoring history, mastery analytics, and spaced-repetition scheduling.
- **Dense Vector Embeddings**: Optional `pgvector` / semantic embedding retrieval alongside TF-IDF keyword search.

---

## Database Design (PostgreSQL 16 + Flyway)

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

### Schema Tables (Flyway `V1` + `V2`)

| Table | Primary Key | Key Columns & Constraints | Foreign Keys & Behavior |
| :--- | :--- | :--- | :--- |
| `users` | `id` (`BIGINT` identity) | `email` (`UNIQUE`), `username` (`UNIQUE`), `password` (BCrypt), `full_name`, `role`, `enabled`, `created_at` | Root ownership anchor |
| `study_documents` | `id` (`BIGINT` identity) | `user_id`, `owner_id`, `original_filename`, `content_type`, `file_type` (`CHECK IN ('pdf','txt','xlsx','xls')`), `file_size_bytes` (`1..5242880`), `storage_key` (`UNIQUE`), `sha256_checksum`, `page_count` (`>=1`), `word_count` (`>=0`) | `user_id -> users(id) ON DELETE CASCADE` |
| `conversations` | `id` (`BIGINT` identity) | `user_id`, `owner_id`, `active_document_id`, `title`, `created_at`, `updated_at` | `user_id -> users(id) CASCADE`; `active_document_id -> study_documents(id) SET NULL` |
| `chat_messages` | `id` (`BIGINT` identity) | `conversation_id`, `sender` (`CHECK IN ('user','ai')`), `content` (`TEXT`), `created_at` | `conversation_id -> conversations(id) ON DELETE CASCADE` |
| `study_notes` | `id` (`BIGINT` identity) | `user_id`, `owner_id`, `document_id`, `source_type` (`CHECK IN ('DOCUMENT_SUMMARY','YOUTUBE_SUMMARY','CUSTOM_NOTE')`), `source_reference`, `title`, `content` (`TEXT`) | `user_id -> users(id) CASCADE`; `document_id -> study_documents(id) SET NULL` |
| `quizzes` | `id` (`BIGINT` identity) | `user_id`, `owner_id`, `document_id`, `title`, `question_count` (`>=0`), `created_at` | `user_id -> users(id) CASCADE`; `document_id -> study_documents(id) SET NULL` |
| `quiz_questions` | `id` (`BIGINT` identity) | `quiz_id`, `question_order` (`>=1`), `question_text`, `option_a..d`, `correct_option` (`CHECK IN ('A','B','C','D')`), `explanation`, `UNIQUE (quiz_id, question_order)` | `quiz_id -> quizzes(id) ON DELETE CASCADE` |
| `flashcards` | `id` (`BIGINT` identity) | `user_id`, `owner_id`, `document_id`, `deck_title`, `card_order` (`>=1`), `front_text`, `back_text`, `created_at` | `user_id -> users(id) CASCADE`; `document_id -> study_documents(id) SET NULL` |
| `flyway_schema_history` | `installed_rank` | Tracks applied SQL migrations (`V1`, `V2`) | Managed by Flyway |

### Normalization Analysis (1NF, 2NF, 3NF & Controlled Redundancies)
- **First Normal Form (1NF):** Every column holds atomic scalar values; multi-item structures such as quiz questions (`quiz_questions`) and individual flashcards (`flashcards`) are stored as separate normalized rows rather than nested JSON or delimited text blobs.
- **Second Normal Form (2NF):** Every table uses a single-column surrogate identity primary key (`id`), eliminating composite primary keys and partial key dependencies. On candidate keys such as `(quiz_id, question_order)` in `quiz_questions`, `email`/`username` in `users`, and `storage_key` in `study_documents`, all non-key attributes depend on the full candidate key.
- **Third Normal Form (3NF):** Document metadata (`original_filename`, `content_type`, `file_type`, `file_size_bytes`, `storage_key`, `sha256_checksum`, `page_count`, `word_count`) is stored once in `study_documents` and referenced via `document_id` (`ON DELETE SET NULL`), preventing transitive duplication across `conversations`, `study_notes`, `quizzes`, and `flashcards` while preserving generated study artifacts if a source file is deleted.
- **Documented Phase 1 Controlled Redundancies (Intentional Denormalizations):**
  1. **`user_id` + `owner_id`:** Both columns exist on `study_documents`, `conversations`, `study_notes`, `quizzes`, and `flashcards` to retain backward compatibility with pre-authentication `owner_id` (`"user:<username>"`) partitioning; when `user_id` is present, `owner_id` is transitively derivable from `users.username`. Phase 2 will drop `owner_id` and enforce `user_id NOT NULL`.
  2. **`deck_title` on `flashcards`:** Repeated across each card row generated in the same deck instead of introducing a separate `flashcard_decks` header table in Phase 1.
  3. **`question_count` on `quizzes`:** Cached/derived count of child `quiz_questions` rows maintained by `Quiz.addQuestion(...)` so the Saved Library sidebar displays question counts without running `COUNT(*)` aggregations.

---

## Fresh-Clone Setup & Run Steps

### 1. Prerequisites
- **Java JDK 21 LTS** (verified on Eclipse Temurin `21.0.13.1`)
- **Apache Maven 3.9+** (or portable Maven at `..\maven\apache-maven-3.9.9\bin\mvn.cmd`)
- **PostgreSQL 16** (either via **Docker Compose** or local **PostgreSQL 16** on `localhost:5432`)
- A **Google Gemini API Key** from [Google AI Studio](https://aistudio.google.com/) (optional for running UI/DB/library/export; required for live AI generation)

### 2. Clone & Configure `.env`
```powershell
git clone https://github.com/mrvivek542/navvv-ai_chatbot_studyHelper.git
cd navvv-ai_chatbot_studyHelper
Copy-Item .env.example .env
```
Edit `.env` (never commit `.env`) and set:
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_PORT`
- `DB_URL=jdbc:postgresql://localhost:5432/studymind`, `DB_USER`, `DB_PASSWORD`
- `GEMINI_API_KEY` (your Gemini API key)
- `APP_STORAGE_DIR=./storage/documents` (external folder outside PostgreSQL for uploaded files)
- `APP_ADMIN_PASSWORD`, `APP_USER_PASSWORD` (optional; set only if you want initial seed accounts created on an empty database)

### 3. Start PostgreSQL 16 & Run the Application

**Option A — Docker Compose PostgreSQL + Local Maven / `run.bat`:**
```powershell
docker compose up -d postgres
```
On Windows, `run.bat` automatically loads `.env`, detects JDK 21, and starts Spring Boot:
```cmd
run.bat
```
Or in PowerShell:
```powershell
Get-Content .env | ForEach-Object { if ($_ -match '^\s*([^#=]+?)=(.*)$') { [Environment]::SetEnvironmentVariable($matches[1].Trim(), $matches[2].Trim(), 'Process') } }
mvn spring-boot:run
```

**Option B — Native Local PostgreSQL 16 (No Docker/WSL):**
Ensure PostgreSQL 16 is listening on `localhost:5432` with role `studymind` and database `studymind` matching `.env`, then execute `run.bat` or `mvn spring-boot:run`.

**Option C — Full Docker Stack (PostgreSQL + App):**
```powershell
docker compose --profile full up --build -d
```

Flyway automatically applies `V1__init_postgres_schema.sql` and `V2__allow_xls_file_type.sql` on an empty database, and Hibernate validates every JPA entity against the schema.

### 4. Access & Automated Tests
- **Web Application:** [http://localhost:8080](http://localhost:8080)
- **Automated Test Suite** (runs in isolated test scope using **H2 in PostgreSQL mode** with Flyway `V1` + `V2` and `ddl-auto=validate`):
```powershell
mvn test
```

---

## API Endpoints Summary

| Method | Endpoint | Auth | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/` | Public | Landing page & interactive study workspace |
| `GET` / `POST` | `/login`, `/register`, `/logout` | Public | Student authentication & registration forms |
| `GET` | `/api/auth/me` | Public | Returns `{authenticated: true/false, ...}` |
| `POST` | `/api/chat/send` | Authenticated | Sanitize query, retrieve RAG chunks, call Gemini, persist turn |
| `GET` / `PATCH` / `DELETE` | `/api/chat/conversations...` | Authenticated | List, rename, read messages, and delete owned sessions |
| `POST` | `/api/documents/upload` | Authenticated | Upload PDF, TXT, XLSX, or XLS (stored externally + metadata in PostgreSQL) |
| `GET` / `DELETE` | `/api/documents/current`, `/clear` | Authenticated | Check or deactivate active RAG document |
| `GET` / `POST` | `/api/search/chunks`, `/test` | Authenticated | Inspect chunks and run TF-IDF similarity search |
| `GET` / `POST` / `DELETE` | `/api/library/documents...` | Authenticated | List, inspect, activate, download, and delete saved documents |
| `GET` / `POST` / `DELETE` | `/api/library/notes...` | Authenticated | List, open, save custom notes (`CUSTOM_NOTE`), and delete notes |
| `GET` / `DELETE` | `/api/library/quizzes...` | Authenticated | List, open interactive quiz questions, and delete quizzes |
| `GET` / `DELETE` | `/api/library/flashcards...` | Authenticated | List, open, and delete flashcards |
| `POST` | `/api/study/summary`, `/mcqs`, `/flashcards` | Authenticated | Generate and persist study aids from active document |
| `POST` | `/api/modern/youtube-summary` | Authenticated | Summarize YouTube lecture and persist as `study_notes` |
| `POST` | `/api/modern/export/pdf`, `/excel` | Authenticated | Export study notes as PDF or Excel (`.xlsx`) |

---

## Responsive Screenshots

Real browser captures verified across desktop, tablet, and mobile viewports:
- **Desktop (`1366x768`):** [`docs/screenshots/desktop-1366px.png`](docs/screenshots/desktop-1366px.png)
- **Signed-In Workspace (`1366x768`):** [`docs/screenshots/signed-in-workspace.png`](docs/screenshots/signed-in-workspace.png)
- **Tablet (`768x1024`):** [`docs/screenshots/tablet-768px.png`](docs/screenshots/tablet-768px.png)
- **Mobile (`360x800`):** [`docs/screenshots/mobile-360px.png`](docs/screenshots/mobile-360px.png)

---

## Known Limitations
- **Live AI Requires API Key:** Without a valid `GEMINI_API_KEY` in `.env`, chat and study-aid generation endpoints remain operational for persistence testing but return a configuration notice instead of live Gemini output.
- **Keyword RAG Retrieval:** Current retrieval uses in-memory TF-IDF keyword similarity rather than semantic vector embeddings (`pgvector`).
- **Single-Node In-Memory Caches:** Active RAG document cache (`DocumentIngestionService`) and sliding-window buckets (`RateLimitingFilter`) are stored in JVM memory (active documents lazily restore from disk + PostgreSQL on restart).
- **Phase 2 Schema Deferred:** Subject tagging (`subjects`), quiz scoring history (`quiz_attempts`), and spaced repetition (`flashcard_reviews`) are design-only in Phase 2.
- **Docker on Windows:** Running `docker-compose.yml` via Docker Desktop requires WSL2 or Hyper-V; machines without WSL2 can run native PostgreSQL 16 directly.

---

## License
This project is open-source and available under the [MIT License](LICENSE).
