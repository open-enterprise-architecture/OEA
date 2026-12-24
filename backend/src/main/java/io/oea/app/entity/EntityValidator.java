package io.oea.app.entity;

import io.oea.core.entity.EntityStore.Fields;
import io.oea.core.entity.EntityStore.StoredEntity;
import io.oea.core.entity.TypedValue;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Validation of an entity against the metamodel (design D2; REQ-149, ADR-022): system fields,
 * conversion of property values by data type, necessity of the active mappings and defaults
 * on create. Merges the input with the stored state (design D3).
 */
public final class EntityValidator {

	static final int NAME_MAX_LENGTH = 255;

	static final int DESCRIPTION_MAX_LENGTH = 2000;

	private EntityValidator() {
	}

	/**
	 * How an empty mandatory property is reported: as an error that blocks the write, or as a
	 * warning {@code MANDATORY_MISSING} (a restore, us-101-entity-restore D2).
	 */
	public enum Necessity {

		ENFORCE, WARN

	}

	/**
	 * Whether the defaults of the mappings fill the values of a new entity: they do on a create, but not when a delta
	 * {@code new} is edited (design D1 of us-177-edit-proposed-entity), where a value the person clears stays empty.
	 */
	public enum Defaults {

		APPLY, SKIP

	}

	/** Whether an active entity with this ID and metatype exists. */
	@FunctionalInterface
	public interface References {

		boolean isActive(int entityId, UUID metatypeId);

	}

	/**
	 * The outcome: errors and warnings, and if valid, the resulting system fields and the
	 * complete set of property values after the write.
	 */
	public record Checked(List<Issue> errors, List<Issue> warnings, MetatypeRules.Metatype metatype, Fields fields,
			Map<UUID, TypedValue> values) {

		public boolean valid() {
			return this.errors.isEmpty();
		}

	}

	/**
	 * Checks an input against the rules.
	 *
	 * @param existing the stored entity on update, {@code null} on create
	 * @param stored its stored property values (empty on create)
	 */
	public static Checked check(EntityInput input, MetatypeRules rules, StoredEntity existing,
			Map<UUID, TypedValue> stored, References references) {
		return check(input, rules, existing, stored, references, false);
	}

	/**
	 * Checks an input against the rules, as an entity of an element metatype or as a connection
	 * (us-036-connection-metatypes D3); the endpoints of a connection are checked by the caller.
	 */
	public static Checked check(EntityInput input, MetatypeRules rules, StoredEntity existing,
			Map<UUID, TypedValue> stored, References references, boolean asConnection) {
		return check(input, rules, existing, stored, references, asConnection, Necessity.ENFORCE);
	}

	/** The message of {@code MANDATORY_MISSING} for the property. */
	public static String mandatoryMessage(String propertyName) {
		return "The mandatory property " + propertyName + " has no value.";
	}

	/**
	 * As {@link #check(EntityInput, MetatypeRules, StoredEntity, Map, References, boolean)}, with
	 * the reporting of empty mandatory properties.
	 */
	public static Checked check(EntityInput input, MetatypeRules rules, StoredEntity existing,
			Map<UUID, TypedValue> stored, References references, boolean asConnection, Necessity necessity) {
		return check(input, rules, existing, stored, references, asConnection, necessity, Defaults.APPLY);
	}

	/**
	 * As above, with the choice whether the defaults fill the values of a new entity ({@code existing} is
	 * {@code null}).
	 */
	public static Checked check(EntityInput input, MetatypeRules rules, StoredEntity existing,
			Map<UUID, TypedValue> stored, References references, boolean asConnection, Necessity necessity,
			Defaults defaults) {
		List<Issue> errors = new ArrayList<>();
		List<Issue> warnings = new ArrayList<>();
		String name = input.name();
		if (name == null || name.isBlank()) {
			errors.add(new Issue("name", "REQUIRED", "The name must not be blank."));
		}
		else if (name.length() > NAME_MAX_LENGTH) {
			errors.add(new Issue("name", "INVALID_VALUE",
					"The name must not be longer than " + NAME_MAX_LENGTH + " characters."));
		}
		if (input.description() != null && input.description().length() > DESCRIPTION_MAX_LENGTH) {
			errors.add(new Issue("description", "INVALID_VALUE",
					"The description must not be longer than " + DESCRIPTION_MAX_LENGTH + " characters."));
		}
		if (input.parentId() != null) {
			errors.add(new Issue("parentId", "NOT_SUPPORTED", "Hierarchies are not supported yet (ADR-021)."));
		}
		if (input.lifecycle() != null) {
			errors.add(new Issue("lifecycle", "NOT_SUPPORTED", "The lifecycle is not supported yet."));
		}
		MetatypeRules.Metatype metatype = rules.metatype(input.metatypeId());
		if (metatype == null) {
			errors.add(new Issue("metatypeId", "METATYPE_NOT_FOUND", "The metatype does not exist."));
			return new Checked(errors, warnings, null, null, Map.of());
		}
		if (metatype.connection() && !asConnection) {
			errors.add(new Issue("metatypeId", "METATYPE_IS_CONNECTION",
					"The metatype is a connection type; connections are written as connections."));
			return new Checked(errors, warnings, metatype, null, Map.of());
		}
		if (!metatype.connection() && asConnection) {
			errors.add(new Issue("connectionMetatypeId", "METATYPE_NOT_CONNECTION",
					"The metatype is not a connection type."));
			return new Checked(errors, warnings, metatype, null, Map.of());
		}
		if (existing != null && !existing.metatypeId().equals(metatype.id())) {
			errors.add(new Issue("metatypeId", "METATYPE_CHANGE_NOT_SUPPORTED",
					"The metatype of an existing entity cannot be changed."));
			return new Checked(errors, warnings, metatype, null, Map.of());
		}

		Map<UUID, TypedValue> values = new HashMap<>(stored);
		if (existing == null && defaults == Defaults.APPLY) {
			metatype.mappings().forEach((definition, mapping) -> {
				if (mapping.defaultValue() != null) {
					values.put(definition, mapping.defaultValue());
				}
			});
		}
		Set<UUID> invalid = new HashSet<>();
		Set<UUID> seen = new HashSet<>();
		for (int i = 0; i < input.properties().size(); i++) {
			EntityInput.PropertyInput property = input.properties().get(i);
			String field = "properties[" + i + "]";
			MetatypeRules.Mapping mapping = metatype.mappings().get(property.propertyDefId());
			if (mapping == null) {
				// REQ-149: a property without active mapping is ignored
				warnings.add(new Issue(field + ".propertyDefId", "PROPERTY_NOT_MAPPED",
						"The property is not mapped to the metatype and was ignored."));
				continue;
			}
			if (!seen.add(property.propertyDefId())) {
				errors.add(new Issue(field + ".propertyDefId", "INVALID_VALUE", "The property is listed twice."));
				continue;
			}
			if (!rules.writable(mapping.definition(), (existing != null) ? existing.id() : null)) {
				// the batch rejects a restricted property the writer may not write first (403, us-126, us-127)
				errors.add(new Issue(field + ".propertyDefId", "RESTRICTED_PROPERTY_NOT_SUPPORTED",
						"The property cannot be written by this writer."));
				continue;
			}
			if (property.value() == null || property.value().isEmpty()) {
				values.remove(property.propertyDefId());
				continue;
			}
			try {
				values.put(property.propertyDefId(), convert(mapping.definition(), property.value(), references));
			}
			catch (InvalidValueException ex) {
				invalid.add(property.propertyDefId());
				errors.add(new Issue(field + ".value", "INVALID_VALUE", ex.getMessage()));
			}
		}
		MetatypeRules.ProblemRule problem = rules.problemRule();
		boolean problemApplies = problem != null && !asConnection && rules.isA(metatype.id(), problem.pattern());
		for (MetatypeRules.Mapping mapping : metatype.mappings().values()) {
			if (values.containsKey(mapping.definition().id())) {
				continue;
			}
			if (!rules.writable(mapping.definition(), (existing != null) ? existing.id() : null)) {
				// only properties the writer can change are checked (us-032-metatype-editing D7)
				continue;
			}
			if (problemApplies && mapping.definition().id().equals(problem.problem())) {
				// the problem rule names this property alone (us-109-patterns-reference-architectures D4)
				continue;
			}
			if ("mandatory".equals(mapping.necessity()) && necessity == Necessity.WARN) {
				warnings.add(new Issue("properties[" + mapping.definition().name() + "]", "MANDATORY_MISSING",
						mandatoryMessage(mapping.definition().name())));
			}
			else if ("mandatory".equals(mapping.necessity())) {
				errors.add(new Issue("properties", "MANDATORY_MISSING", mandatoryMessage(mapping.definition().name())));
			}
			else if ("warning".equals(mapping.necessity())) {
				warnings.add(new Issue("properties[" + mapping.definition().name() + "]", "VALUE_MISSING",
						"The property " + mapping.definition().name() + " should have a value."));
			}
		}
		MetatypeRules.IndustryRule industry = rules.industryRule();
		if (industry != null && !asConnection) {
			UUID covered = industry.coveredBy(rules, metatype.id());
			TypedValue level = values.get(industry.continuumLevel());
			MetatypeRules.Definition industryDefinition = rules.definition(industry.industry());
			if (covered != null && level != null && industry.industryLevel().equals(level.enumValue())
					&& !values.containsKey(industry.industry()) && industryDefinition != null) {
				// the rule applies to the state after the write (us-107-continuum-building-blocks D4)
				String kind = covered.equals(industry.abb()) ? "An ABB" : "A reference architecture";
				errors.add(new Issue("properties[" + industryDefinition.name() + "]", "INDUSTRY_REQUIRED",
						kind + " on the industry level needs a value of " + industryDefinition.name() + "."));
			}
		}
		if (problemApplies && !values.containsKey(problem.problem()) && !invalid.contains(problem.problem())) {
			MetatypeRules.Definition problemDefinition = rules.definition(problem.problem());
			if (problemDefinition != null) {
				errors.add(new Issue("properties[" + problemDefinition.name() + "]", "PROBLEM_REQUIRED",
						problemDefinition.name() + " is a mandatory field."));
			}
		}
		String description = (input.description() != null) ? input.description()
				: (existing != null) ? existing.description() : "";
		boolean logical = (input.logical() != null) ? input.logical() : (existing == null || existing.logical());
		Fields fields = new Fields(metatype.id(), name, description, logical,
				(existing != null) ? existing.externalId() : input.externalId());
		return new Checked(errors, warnings, metatype, fields, values);
	}

	/**
	 * Whether the property definition accepts the value as it is written by clients: data type,
	 * length, range, pattern, enumeration values and an active referenced entity
	 * (us-101-entity-restore D2).
	 */
	public static boolean accepts(MetatypeRules.Definition definition, String value, References references) {
		try {
			convert(definition, value, references);
			return true;
		}
		catch (InvalidValueException ex) {
			return false;
		}
	}

	/**
	 * The typed value of a value written by a client, or {@code null} when the definition does not
	 * accept it (us-152-solution-go-live D3, an own value of a conflict resolution).
	 */
	public static TypedValue typed(MetatypeRules.Definition definition, String value, References references) {
		try {
			return convert(definition, value, references);
		}
		catch (InvalidValueException ex) {
			return null;
		}
	}

	private static TypedValue convert(MetatypeRules.Definition definition, String value, References references) {
		return switch (definition.dataType()) {
			case "string", "text", "url" -> text(definition, value);
			case "integer" -> integer(definition, value);
			case "boolean" -> switch (value) {
				case "true" -> TypedValue.ofBoolean(true);
				case "false" -> TypedValue.ofBoolean(false);
				default -> throw new InvalidValueException("The value must be true or false.");
			};
			case "date" -> {
				try {
					yield TypedValue.ofDate(LocalDate.parse(value));
				}
				catch (DateTimeParseException ex) {
					throw new InvalidValueException("The value must be a date (YYYY-MM-DD).");
				}
			}
			case "enum" -> {
				if (!definition.enumValues().contains(value)) {
					throw new InvalidValueException("The value is not one of the values of " + definition.name() + ".");
				}
				yield TypedValue.ofEnum(value);
			}
			case "reference" -> {
				int entityId;
				try {
					entityId = Integer.parseInt(value);
				}
				catch (NumberFormatException ex) {
					throw new InvalidValueException("The value must be an entity ID.");
				}
				if (!references.isActive(entityId, definition.refMetatypeId())) {
					throw new InvalidValueException("The referenced entity does not exist or has another metatype.");
				}
				yield TypedValue.ofReference(entityId);
			}
			default -> throw new InvalidValueException("The data type " + definition.dataType() + " is not supported.");
		};
	}

	private static TypedValue text(MetatypeRules.Definition definition, String value) {
		if (definition.maxLength() != null && value.length() > definition.maxLength()) {
			throw new InvalidValueException(
					"The value must not be longer than " + definition.maxLength() + " characters.");
		}
		if (definition.pattern() != null && !matches(definition.pattern(), value)) {
			throw new InvalidValueException("The value does not match the pattern of " + definition.name() + ".");
		}
		if ("url".equals(definition.dataType()) && !isWebUrl(value)) {
			throw new InvalidValueException("The value must be an absolute http or https URL.");
		}
		return TypedValue.ofText(value);
	}

	private static TypedValue integer(MetatypeRules.Definition definition, String value) {
		long number;
		try {
			number = Long.parseLong(value);
		}
		catch (NumberFormatException ex) {
			throw new InvalidValueException("The value must be an integer.");
		}
		BigDecimal decimal = BigDecimal.valueOf(number);
		if (definition.minValue() != null && decimal.compareTo(definition.minValue()) < 0) {
			throw new InvalidValueException("The value must be at least " + definition.minValue().toPlainString() + ".");
		}
		if (definition.maxValue() != null && decimal.compareTo(definition.maxValue()) > 0) {
			throw new InvalidValueException("The value must be at most " + definition.maxValue().toPlainString() + ".");
		}
		return TypedValue.ofInteger(number);
	}

	private static boolean matches(String pattern, String value) {
		try {
			return Pattern.compile(pattern).matcher(value).matches();
		}
		catch (PatternSyntaxException ex) {
			throw new InvalidValueException("The pattern of the property is invalid.");
		}
	}

	private static boolean isWebUrl(String value) {
		try {
			URI uri = new URI(value);
			return uri.isAbsolute() && uri.getHost() != null
					&& ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
		}
		catch (URISyntaxException ex) {
			return false;
		}
	}

	private static final class InvalidValueException extends RuntimeException {

		InvalidValueException(String message) {
			super(message, null, false, false);
		}

	}

}
