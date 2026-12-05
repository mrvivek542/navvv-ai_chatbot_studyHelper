-- ============================================================================
-- StudyMind AI — Schema Migration (V2): Allow legacy .xls Excel files
-- ============================================================================
ALTER TABLE study_documents DROP CONSTRAINT chk_study_documents_file_type;

ALTER TABLE study_documents
    ADD CONSTRAINT chk_study_documents_file_type
    CHECK (file_type IN ('pdf', 'txt', 'xlsx', 'xls'));
