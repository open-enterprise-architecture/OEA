package io.oea.core.diagram;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The sticky notes of the diagrams and their links to shapes (V74, change us-165-diagram-notes-and-threads D1): all SQL of
 * the notes lives here (ADR-051). The caller holds the row lock of the diagram when it writes.
 */
@Repository
public class DiagramNoteStore {

	private final JdbcTemplate jdbc;

	public DiagramNoteStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A stored note with all its links (the links to hidden shapes included) and the names of its authors. */
	public record StoredNote(UUID id, String text, String color, boolean hiddenInExport, BigDecimal x, BigDecimal y,
			BigDecimal width, BigDecimal height, int z, long createdBy, String createdByName, Instant createdAt,
			long updatedBy, String updatedByName, Instant updatedAt, Set<UUID> links) {
	}

	/** A note row to insert or update. */
	public record NoteWrite(UUID id, String text, String color, boolean hiddenInExport, BigDecimal x, BigDecimal y,
			BigDecimal width, BigDecimal height, int z, long personId, Instant at) {
	}

	/** A link of a note to a shape. */
	public record Link(UUID noteId, UUID shapeId) {
	}

	/** The notes of the diagram in drawing order ({@code z}, then ID), with all their links. */
	public List<StoredNote> stored(UUID diagramId) {
		Map<UUID, Set<UUID>> links = new LinkedHashMap<>();
		this.jdbc.query("""
				SELECT l.note_id, l.shape_id FROM diagram_note_links l JOIN diagram_notes n ON n.id = l.note_id
				WHERE n.diagram_id = ? ORDER BY l.shape_id""",
				(rs) -> {
					links.computeIfAbsent(rs.getObject(1, UUID.class), (id) -> new LinkedHashSet<>())
						.add(rs.getObject(2, UUID.class));
				}, diagramId);
		return this.jdbc.query("""
				SELECT n.id, n.text, n.color, n.hidden_in_export, n.x_pt, n.y_pt, n.width_pt, n.height_pt, n.z_order,
				       n.created_by, c.name, n.created_at, n.updated_by, u.name, n.updated_at
				FROM diagram_notes n JOIN persons c ON c.id = n.created_by JOIN persons u ON u.id = n.updated_by
				WHERE n.diagram_id = ? ORDER BY n.z_order, n.id""",
				(rs, n) -> new StoredNote(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
						rs.getBoolean(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
						rs.getBigDecimal(8), rs.getInt(9), rs.getLong(10), rs.getString(11),
						rs.getTimestamp(12).toInstant(), rs.getLong(13), rs.getString(14), rs.getTimestamp(15).toInstant(),
						links.getOrDefault(rs.getObject(1, UUID.class), new LinkedHashSet<>())),
				diagramId);
	}

	/** The links of the notes of the diagram to shapes that are shown (their entity is not deleted), per note. */
	public Map<UUID, List<UUID>> shownLinks(UUID diagramId) {
		Map<UUID, List<UUID>> shown = new LinkedHashMap<>();
		this.jdbc.query("""
				SELECT l.note_id, l.shape_id FROM diagram_note_links l
				JOIN diagram_notes n ON n.id = l.note_id
				JOIN diagram_shapes s ON s.id = l.shape_id JOIN entities e ON e.id = s.entity_id
				WHERE n.diagram_id = ? AND e.deleted_at IS NULL ORDER BY l.shape_id""",
				(rs) -> {
					shown.computeIfAbsent(rs.getObject(1, UUID.class), (id) -> new ArrayList<>())
						.add(rs.getObject(2, UUID.class));
				}, diagramId);
		return shown;
	}

	/** The IDs of the notes linked to the shapes, as pairs; used to name the links a shape removal takes along. */
	public List<Link> linksOfShapes(UUID diagramId, Collection<UUID> shapeIds) {
		if (shapeIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT l.note_id, l.shape_id FROM diagram_note_links l JOIN diagram_notes n ON n.id = l.note_id
				WHERE n.diagram_id = ? AND l.shape_id = ANY (?::uuid[])""",
				(rs, n) -> new Link(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), diagramId,
				(Object) shapeIds.stream().map(UUID::toString).toArray(String[]::new));
	}

	public void insert(UUID diagramId, List<NoteWrite> notes) {
		List<Object[]> rows = new ArrayList<>();
		for (NoteWrite note : notes) {
			Timestamp at = Timestamp.from(note.at());
			rows.add(new Object[] { note.id(), diagramId, note.text(), note.color(), note.hiddenInExport(), note.x(),
					note.y(), note.width(), note.height(), note.z(), note.personId(), at, note.personId(), at });
		}
		this.jdbc.batchUpdate("""
				INSERT INTO diagram_notes (id, diagram_id, text, color, hidden_in_export, x_pt, y_pt, width_pt, height_pt,
				    z_order, created_by, created_at, updated_by, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", rows);
	}

	public void update(UUID diagramId, List<NoteWrite> notes) {
		List<Object[]> rows = new ArrayList<>();
		for (NoteWrite note : notes) {
			rows.add(new Object[] { note.text(), note.color(), note.hiddenInExport(), note.x(), note.y(), note.width(),
					note.height(), note.z(), note.personId(), Timestamp.from(note.at()), note.id(), diagramId });
		}
		this.jdbc.batchUpdate("""
				UPDATE diagram_notes SET text = ?, color = ?, hidden_in_export = ?, x_pt = ?, y_pt = ?, width_pt = ?,
				    height_pt = ?, z_order = ?, updated_by = ?, updated_at = ?
				WHERE id = ? AND diagram_id = ?""", rows);
	}

	/** Deletes the notes with their links (the cascade). */
	public void delete(UUID diagramId, Collection<UUID> noteIds) {
		if (noteIds.isEmpty()) {
			return;
		}
		this.jdbc.update("DELETE FROM diagram_notes WHERE diagram_id = ? AND id = ANY (?::uuid[])", diagramId,
				(Object) noteIds.stream().map(UUID::toString).toArray(String[]::new));
	}

	public void addLinks(List<Link> links) {
		this.jdbc.batchUpdate("INSERT INTO diagram_note_links (note_id, shape_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
				links.stream().map((link) -> new Object[] { link.noteId(), link.shapeId() }).toList());
	}

	public void removeLinks(List<Link> links) {
		this.jdbc.batchUpdate("DELETE FROM diagram_note_links WHERE note_id = ? AND shape_id = ?",
				links.stream().map((link) -> new Object[] { link.noteId(), link.shapeId() }).toList());
	}

}
