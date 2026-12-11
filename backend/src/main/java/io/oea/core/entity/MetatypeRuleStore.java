package io.oea.core.entity;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The rows the write rules of entities are built from (ADR-051: SQL only in core): property
 * definitions with their enumeration values, the metatypes of a configuration, the mappings
 * active on a date (the latest {@code valid_from} per metatype and property, ADR-022) and the
 * endpoint constraints of connection metatypes. {@code app.entity.MetatypeRules} assembles them.
 */
@Repository
public class MetatypeRuleStore {

	private final JdbcTemplate jdbc;

	public MetatypeRuleStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A property definition with the constraints of its data type and its enumeration values. */
	public record DefinitionRow(UUID id, String name, String dataType, Integer maxLength, BigDecimal minValue,
			BigDecimal maxValue, String pattern, String visibilityMode, UUID refMetatypeId, Set<String> enumValues) {
	}

	/**
	 * A metatype of the configuration, with its direct base type or {@code null}; {@code composition}
	 * marks the connection metatype of the automatic composition (US-135).
	 */
	public record MetatypeRow(UUID id, String name, boolean connection, UUID baseId, boolean composition) {

		public MetatypeRow(UUID id, String name, boolean connection, UUID baseId) {
			this(id, name, connection, baseId, false);
		}

	}

	/** A mapping active on the date, in display order; {@code defaultValue} is {@code null} without one. */
	public record MappingRow(UUID metatypeId, UUID propertyDefId, String necessity, TypedValue defaultValue) {
	}

	/** An allowed endpoint metatype of a connection metatype. */
	public record ConstraintRow(UUID metatypeId, boolean source, UUID allowedMetatypeId) {
	}

	/** Every property definition by ID. */
	public Map<UUID, DefinitionRow> definitions() {
		Map<UUID, Set<String>> enumValues = new HashMap<>();
		this.jdbc.query("SELECT property_def_id, value FROM property_enum_values", (rs) -> {
			enumValues.computeIfAbsent(rs.getObject(1, UUID.class), (k) -> new HashSet<>()).add(rs.getString(2));
		});
		Map<UUID, DefinitionRow> definitions = new HashMap<>();
		this.jdbc.query("""
				SELECT id, name, data_type, max_length, min_value, max_value, pattern, visibility_mode, ref_metatype_id
				FROM property_definitions""", (rs) -> {
			UUID id = rs.getObject(1, UUID.class);
			definitions.put(id, new DefinitionRow(id, rs.getString(2), rs.getString(3), rs.getObject(4, Integer.class),
					rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getString(7), rs.getString(8),
					rs.getObject(9, UUID.class), Set.copyOf(enumValues.getOrDefault(id, Set.of()))));
		});
		return definitions;
	}

	/** The metatypes of the configuration. */
	public List<MetatypeRow> metatypes(UUID configId) {
		return this.jdbc.query("""
				SELECT id, name, is_connection, base_metatype_id, is_composition FROM metatypes WHERE config_id = ?""",
				(rs, n) -> new MetatypeRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3),
						rs.getObject(4, UUID.class), rs.getBoolean(5)),
				configId);
	}

	/** The mappings active on the date, ordered by display order. */
	public List<MappingRow> mappings(LocalDate date) {
		List<MappingRow> rows = new ArrayList<>();
		this.jdbc.query("""
				SELECT metatype_id, property_def_id, necessity, default_value_text, default_value_int, default_value_bool,
				       default_value_date, default_value_ref, default_value_enum
				FROM (SELECT DISTINCT ON (metatype_id, property_def_id) *
				      FROM metatype_property_mappings WHERE valid_from <= ?
				      ORDER BY metatype_id, property_def_id, valid_from DESC) active
				ORDER BY sort_order, property_def_id""", (rs) -> {
			Date defaultDate = rs.getDate(7);
			TypedValue defaultValue = new TypedValue(rs.getString(4), rs.getObject(5, Long.class),
					rs.getObject(6, Boolean.class), (defaultDate != null) ? defaultDate.toLocalDate() : null,
					rs.getObject(8, Integer.class), rs.getString(9));
			rows.add(new MappingRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
					(defaultValue.asText() != null) ? defaultValue : null));
		}, Date.valueOf(date));
		return rows;
	}

	/** A metatype and a property definition of which at least one mapping entry is not the organization's own. */
	public record PackageMappingRow(UUID metatypeId, UUID propertyDefId) {
	}

	/**
	 * The mappings of which any entry, whatever its date, has a scope other than {@code organization}: the
	 * package content of a metatype (ADR-049; design D5 of us-108-sbb-governance-protection). A necessity
	 * override of the organization is a further entry and does not make the property its own.
	 */
	public List<PackageMappingRow> packageMappings() {
		return this.jdbc.query("""
				SELECT DISTINCT metatype_id, property_def_id FROM metatype_property_mappings
				WHERE scope <> 'organization'""",
				(rs, n) -> new PackageMappingRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)));
	}

	/** The endpoint constraints of all connection metatypes. */
	public List<ConstraintRow> constraints() {
		return this.jdbc.query("SELECT metatype_id, direction, allowed_metatype_id FROM metatype_connection_constraints",
				(rs, n) -> new ConstraintRow(rs.getObject(1, UUID.class), "source".equals(rs.getString(2)),
						rs.getObject(3, UUID.class)));
	}

	/**
	 * The parts of the continuum model that the industry rule needs (design D4 of
	 * us-107-continuum-building-blocks, extended to reference architectures by D5 of
	 * us-109-patterns-reference-architectures): the ABB and reference architecture metatypes, the continuum
	 * level property with the text of the industry level value, and the industry property; a part is
	 * {@code null} while unset.
	 */
	public record IndustryRow(UUID abb, UUID referenceArchitecture, UUID continuumLevel, String industryLevel,
			UUID industry) {
	}

	/**
	 * The parts of the problem rule (design D4 of us-109-patterns-reference-architectures): the pattern
	 * metatype and the problem property; a part is {@code null} while unset.
	 */
	public record ProblemRow(UUID pattern, UUID problem) {
	}

	/** The parts of the problem rule. */
	public ProblemRow problem() {
		return this.jdbc.queryForObject(
				"SELECT m.pattern_metatype_id, m.problem_property_id FROM continuum_model m WHERE m.id = 1",
				(rs, n) -> new ProblemRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)));
	}

	/** The parts of the industry rule. */
	public IndustryRow industry() {
		return this.jdbc.queryForObject("""
				SELECT m.abb_metatype_id, m.reference_architecture_metatype_id, m.continuum_level_property_id,
				       (SELECT value FROM property_enum_values WHERE id = m.industry_level_value_id),
				       m.industry_property_id
				FROM continuum_model m WHERE m.id = 1""",
				(rs, n) -> new IndustryRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class)));
	}

}
