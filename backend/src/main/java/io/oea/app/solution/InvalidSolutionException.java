package io.oea.app.solution;

import io.oea.app.entity.Issue;
import io.oea.app.shared.InvalidInputException;
import java.util.List;
import java.util.UUID;

/**
 * The solution or one of its deltas cannot be stored: a blank or taken name (REQ-038), or a delta
 * that violates the metamodel or a rule of the solution (REQ-040). Nothing was stored.
 */
public class InvalidSolutionException extends InvalidInputException {

	private final List<Issue> errors;

	private final UUID deltaId;

	InvalidSolutionException(String field, String message) {
		this(List.of(new Issue(field, "INVALID_VALUE", message)));
	}

	InvalidSolutionException(List<Issue> errors) {
		this(errors, null);
	}

	/** With the delta that exists, for the code {@code DELTA_EXISTS} (design D6 of us-168-presence-and-concurrent-editing). */
	InvalidSolutionException(List<Issue> errors, UUID deltaId) {
		super(errors.size() == 1 ? errors.get(0).message()
				: String.join(" ", errors.stream().map(Issue::message).toList()));
		this.errors = List.copyOf(errors);
		this.deltaId = deltaId;
	}

	@Override
	public java.util.Map<String, Object> extensions() {
		return (this.deltaId != null) ? java.util.Map.of("deltaId", this.deltaId.toString()) : java.util.Map.of();
	}

	/** The rejected fields, for {@code invalidFields}. */
	public List<String> getFields() {
		return this.errors.stream().map(Issue::field).distinct().toList();
	}

	/** One entry per rejected field with its message, for {@code errors}. */
	public List<Issue> getErrors() {
		return this.errors;
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Invalid solution";
	}

	@Override
	public List<String> invalidFields() {
		return getFields();
	}

	@Override
	public List<InvalidInputException.Error> errors() {
		return this.errors.stream()
			.map((issue) -> new InvalidInputException.Error(issue.field(), issue.code(), issue.message()))
			.toList();
	}

}
