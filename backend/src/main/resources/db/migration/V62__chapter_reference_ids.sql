-- Reference IDs of the chapters of solution documents (change us-131-chapter-cross-references D4; US-131, REQ-134;
-- docs/data-model.puml, business-objects/document-collection.md). Runs as oea_owner.

-- The ID a chapter reference ({{name#chapter:<id>}} in the text of a chapter) points to. Chapter IDs change with every
-- copy into a solution, the reference ID is kept by every copy: the ID of the repository chapter, or the ID of the
-- chapter first created in a solution. The go-live gives a created chapter its reference ID as repository ID.
ALTER TABLE solution_document_chapters ADD COLUMN reference_id UUID;
UPDATE solution_document_chapters SET reference_id = COALESCE(base_chapter_id, id);
-- a repository chapter copied twice into one document (not possible by the service) keeps its own ID as reference
UPDATE solution_document_chapters SET reference_id = id WHERE id IN (
    SELECT id FROM (SELECT id, row_number() OVER (PARTITION BY document_id, reference_id ORDER BY id) AS n
                    FROM solution_document_chapters) AS numbered WHERE n > 1);
ALTER TABLE solution_document_chapters ALTER COLUMN reference_id SET NOT NULL;
ALTER TABLE solution_document_chapters ADD CONSTRAINT solution_document_chapters_reference_unique
    UNIQUE (document_id, reference_id);

-- A chapter without a reference ID is its own reference: a chapter added in a solution, and a row inserted by hand
CREATE FUNCTION solution_document_chapters_reference_id() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.reference_id := COALESCE(NEW.reference_id, NEW.id);
    RETURN NEW;
END
$$;
CREATE TRIGGER solution_document_chapters_reference_id BEFORE INSERT ON solution_document_chapters
    FOR EACH ROW EXECUTE FUNCTION solution_document_chapters_reference_id();
