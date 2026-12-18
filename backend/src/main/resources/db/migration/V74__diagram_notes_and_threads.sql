-- Sticky notes and comment threads of diagrams (change us-165-diagram-notes-and-threads D1, D3, D6; US-165, REQ-200,
-- REQ-201; docs/data-model.puml, business-objects/diagram-note.md, business-objects/comment-thread.md). Runs as oea_owner.

-- A sticky note: Markdown text, colour, position and size in pt (as the shapes), the drawing order among the notes.
CREATE TABLE diagram_notes (
    id               UUID         PRIMARY KEY,
    diagram_id       UUID         NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    -- 1 to 4000 characters (code points); the service rejects a text of white space only
    text             TEXT         NOT NULL CONSTRAINT diagram_notes_text_check CHECK (char_length(text) BETWEEN 1 AND 4000),
    color            TEXT         NOT NULL DEFAULT 'yellow'
                                  CONSTRAINT diagram_notes_color_check CHECK (color IN ('yellow', 'blue', 'green', 'pink', 'grey')),
    hidden_in_export BOOLEAN      NOT NULL DEFAULT false,
    x_pt             NUMERIC(9,2) NOT NULL CONSTRAINT diagram_notes_x_check CHECK (x_pt BETWEEN -100000 AND 100000),
    y_pt             NUMERIC(9,2) NOT NULL CONSTRAINT diagram_notes_y_check CHECK (y_pt BETWEEN -100000 AND 100000),
    width_pt         NUMERIC(7,2) NOT NULL CONSTRAINT diagram_notes_width_check CHECK (width_pt BETWEEN 1 AND 10000),
    height_pt        NUMERIC(7,2) NOT NULL CONSTRAINT diagram_notes_height_check CHECK (height_pt BETWEEN 1 AND 10000),
    z_order          INTEGER      NOT NULL CONSTRAINT diagram_notes_z_check CHECK (z_order BETWEEN 0 AND 100000),
    created_by       BIGINT       NOT NULL REFERENCES persons (id),
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_by       BIGINT       NOT NULL REFERENCES persons (id),
    updated_at       TIMESTAMPTZ  NOT NULL
);

CREATE INDEX diagram_notes_diagram ON diagram_notes (diagram_id, z_order, id);

-- The visual link of a note to a shape: a line without semantics. A removed shape takes its links with it; the save and
-- the operations delete shapes by ID and update kept shapes in place, so the links of kept shapes survive every write.
CREATE TABLE diagram_note_links (
    note_id  UUID NOT NULL REFERENCES diagram_notes (id) ON DELETE CASCADE,
    shape_id UUID NOT NULL REFERENCES diagram_shapes (id) ON DELETE CASCADE,
    PRIMARY KEY (note_id, shape_id)
);

CREATE INDEX diagram_note_links_shape ON diagram_note_links (shape_id);

-- A comment thread: anchored to a shape, an edge or a position. The anchor target has no foreign key, because the thread
-- outlives the element (detached, computed from the diagram). x and y are the place of the anchor, kept at the last
-- position when the element is removed.
CREATE TABLE comment_threads (
    id            UUID         PRIMARY KEY,
    diagram_id    UUID         NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    anchor_kind   TEXT         NOT NULL CONSTRAINT comment_threads_anchor_kind CHECK (anchor_kind IN ('shape', 'edge', 'position')),
    anchor_target UUID         NULL,
    x_pt          NUMERIC(9,2) NOT NULL CONSTRAINT comment_threads_x_check CHECK (x_pt BETWEEN -100000 AND 100000),
    y_pt          NUMERIC(9,2) NOT NULL CONSTRAINT comment_threads_y_check CHECK (y_pt BETWEEN -100000 AND 100000),
    status        TEXT         NOT NULL DEFAULT 'open' CONSTRAINT comment_threads_status CHECK (status IN ('open', 'resolved')),
    resolved_by   BIGINT       NULL REFERENCES persons (id),
    resolved_at   TIMESTAMPTZ  NULL,
    created_by    BIGINT       NOT NULL REFERENCES persons (id),
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT comment_threads_anchor_target CHECK ((anchor_kind = 'position') = (anchor_target IS NULL)),
    CONSTRAINT comment_threads_resolved CHECK ((status = 'resolved') = (resolved_by IS NOT NULL)
        AND (status = 'resolved') = (resolved_at IS NOT NULL))
);

CREATE INDEX comment_threads_diagram ON comment_threads (diagram_id, created_at, id);
CREATE INDEX comment_threads_target ON comment_threads (anchor_target) WHERE anchor_target IS NOT NULL;

-- A comment. A deleted comment keeps its row (it counts toward the 200 of a thread) without text and mentions.
CREATE TABLE thread_comments (
    id         UUID        PRIMARY KEY,
    thread_id  UUID        NOT NULL REFERENCES comment_threads (id) ON DELETE CASCADE,
    sort_id    BIGSERIAL   NOT NULL,
    author_id  BIGINT      NOT NULL REFERENCES persons (id),
    text       TEXT        NULL CONSTRAINT thread_comments_text_check CHECK (text IS NULL OR char_length(text) BETWEEN 1 AND 4000),
    created_at TIMESTAMPTZ NOT NULL,
    edited_at  TIMESTAMPTZ  NULL,
    deleted_at TIMESTAMPTZ  NULL,
    CONSTRAINT thread_comments_deleted CHECK ((deleted_at IS NULL) = (text IS NOT NULL))
);

CREATE INDEX thread_comments_thread ON thread_comments (thread_id, sort_id);
CREATE INDEX thread_comments_author ON thread_comments (author_id);

CREATE TABLE thread_comment_mentions (
    comment_id UUID   NOT NULL REFERENCES thread_comments (id) ON DELETE CASCADE,
    person_id  BIGINT NOT NULL REFERENCES persons (id),
    PRIMARY KEY (comment_id, person_id)
);

-- The operation log knows the target type note (change us-165 D1).
ALTER TABLE diagram_operations DROP CONSTRAINT diagram_operations_target_type;
ALTER TABLE diagram_operations ADD CONSTRAINT diagram_operations_target_type
    CHECK (target_type IN ('shape', 'edge', 'line', 'entity', 'connection', 'note'));

-- The four kinds of the notifications of comment threads (change us-165 D6).
ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check CHECK (kind IN ('approval-requested',
    'approval-approved', 'approval-rejected', 'approval-expired', 'approval-cancelled', 'privileged-change',
    'comment-mentioned', 'comment-replied', 'thread-resolved', 'thread-reopened'));

REVOKE ALL ON diagram_notes, diagram_note_links, comment_threads, thread_comments, thread_comment_mentions FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE, DELETE ON diagram_notes TO oea_app;
GRANT SELECT, INSERT, DELETE ON diagram_note_links TO oea_app;
GRANT SELECT, INSERT, UPDATE ON comment_threads TO oea_app;
GRANT SELECT, INSERT, UPDATE ON thread_comments TO oea_app;
GRANT SELECT, INSERT, DELETE ON thread_comment_mentions TO oea_app;
GRANT USAGE ON SEQUENCE thread_comments_sort_id_seq TO oea_app;
