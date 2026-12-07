package io.oea.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.access.AccessConflictException;
import io.oea.app.access.InvalidServiceAccountException;
import io.oea.app.access.InvalidStatusTransitionException;
import io.oea.app.access.LastAdminPathException;
import io.oea.app.access.LastSecondFactorException;
import io.oea.app.access.PasswordAlreadySetException;
import io.oea.app.access.PasswordPolicyUnsatisfiableException;
import io.oea.app.access.SodConflictException;
import io.oea.app.entity.DeletedEntityException;
import io.oea.app.entity.EntityNotDeletedException;
import io.oea.app.entity.InvalidDeletionException;
import io.oea.app.entity.Issue;
import io.oea.app.hierarchy.InvalidHierarchyException;
import io.oea.app.history.InvalidHistoryQueryException;
import io.oea.app.history.InvalidRestoreSelectionException;
import io.oea.app.login.PasskeysUnavailableException;
import io.oea.app.navigation.InvalidTreeException;
import io.oea.app.rendering.DiagramRendering;
import io.oea.app.shared.ConflictException;
import io.oea.app.shared.InvalidAccessRequestException;
import io.oea.app.shared.InvalidInputException;
import io.oea.app.solution.InvalidPlateauException;
import io.oea.app.solution.InvalidSolutionException;
import io.oea.app.solution.InvalidSolutionQueryException;
import io.oea.app.solution.PlateauInUseException;
import io.oea.app.solution.PlateauNotNextException;
import io.oea.app.solution.PlateauSolutionException;
import io.oea.app.solution.SolutionCompletedException;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The two handlers of the base exceptions (design D3 of arch-backend-class-split): the response of
 * each base with test subclasses, and the response of each of the 25 feature exceptions that extend
 * a base, which answered the same before the bases.
 */
class BaseExceptionHandlerTests {

	private final ApiExceptionHandler handler = new ApiExceptionHandler(null, null);

	private static final class Invalid extends InvalidInputException {

		private final Kind kind;

		private final List<String> fields;

		private final List<Error> errors;

		Invalid(Kind kind, List<String> fields, List<Error> errors) {
			super("Detail of the problem.");
			this.kind = kind;
			this.fields = fields;
			this.errors = errors;
		}

		@Override
		public Kind kind() {
			return this.kind;
		}

		@Override
		public String title() {
			return "Test title";
		}

		@Override
		public List<String> invalidFields() {
			return this.fields;
		}

		@Override
		public List<Error> errors() {
			return this.errors;
		}

	}

	private static final class Conflict extends ConflictException {

		Conflict() {
			super("The state conflicts.");
		}

		@Override
		public String type() {
			return "test-conflict";
		}

		@Override
		public String title() {
			return "Test conflict";
		}

	}

	static Stream<Arguments> bases() {
		InvalidInputException.Error error = new InvalidInputException.Error("name", "REQUIRED", "The name is required.");
		return Stream.of(
				Arguments.of(InvalidInputException.Kind.REQUEST, HttpStatus.BAD_REQUEST, List.of("a", "b"), null),
				Arguments.of(InvalidInputException.Kind.CONTENT, HttpStatus.UNPROCESSABLE_CONTENT, List.of("a", "b"),
						null),
				Arguments.of(InvalidInputException.Kind.REQUEST, HttpStatus.BAD_REQUEST, List.of(), null),
				Arguments.of(InvalidInputException.Kind.CONTENT, HttpStatus.UNPROCESSABLE_CONTENT, List.of(), null),
				Arguments.of(InvalidInputException.Kind.CONTENT, HttpStatus.UNPROCESSABLE_CONTENT, List.of("name"),
						List.of(error)),
				Arguments.of(InvalidInputException.Kind.CONTENT, HttpStatus.UNPROCESSABLE_CONTENT, List.of("name"),
						List.of()));
	}

	@ParameterizedTest
	@MethodSource("bases")
	void invalidInputIsAValidationProblemWithTheStatusOfItsKind(InvalidInputException.Kind kind, HttpStatus status,
			List<String> fields, List<InvalidInputException.Error> errors) {
		ResponseEntity<ProblemDetail> response = this.handler.invalidInput(new Invalid(kind, fields, errors));

		assertThat(response.getStatusCode().value()).isEqualTo(status.value());
		ProblemDetail problem = response.getBody();
		assertThat(problem.getStatus()).isEqualTo(status.value());
		assertThat(problem.getType().toString()).isEqualTo("urn:oea:problem:validation-failed");
		assertThat(problem.getTitle()).isEqualTo("Test title");
		assertThat(problem.getDetail()).isEqualTo("Detail of the problem.");
		assertThat(problem.getProperties()).containsEntry("invalidFields", fields);
		if (errors == null) {
			assertThat(problem.getProperties()).doesNotContainKey("errors");
		}
		else {
			assertThat(problem.getProperties()).containsEntry("errors", errors.stream()
				.map((entry) -> Map.of("field", entry.field(), "code", entry.code(), "message", entry.message()))
				.toList());
		}
	}

	@Test
	void conflictIsAProblemOfItsOwnTypeWithoutInvalidFields() {
		ResponseEntity<ProblemDetail> response = this.handler.conflict(new Conflict());

		assertThat(response.getStatusCode().value()).isEqualTo(409);
		ProblemDetail problem = response.getBody();
		assertThat(problem.getStatus()).isEqualTo(409);
		assertThat(problem.getType().toString()).isEqualTo("urn:oea:problem:test-conflict");
		assertThat(problem.getTitle()).isEqualTo("Test conflict");
		assertThat(problem.getDetail()).isEqualTo("The state conflicts.");
		assertThat(problem.getProperties()).isNull();
	}

	@RestController
	static class Throwing {

		@GetMapping("/invalid")
		String invalid() {
			throw new Invalid(InvalidInputException.Kind.CONTENT, List.of("name"), List.of());
		}

		@GetMapping("/conflict")
		String conflict() {
			throw new Conflict();
		}

	}

	@ParameterizedTest
	@ValueSource(strings = { "/invalid", "/conflict" })
	void theProblemsAreWrittenAsProblemJson(String path) throws Exception {
		MockMvc mvc = MockMvcBuilders.standaloneSetup(new Throwing())
			.setControllerAdvice(new ApiExceptionHandler(null, null))
			.build();

		mvc.perform(MockMvcRequestBuilders.get(path))
			.andExpect(MockMvcResultMatchers.content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(MockMvcResultMatchers.jsonPath("$.type").value(org.hamcrest.Matchers.startsWith("urn:oea:problem:")));
	}

	static Stream<Arguments> invalidExceptions() {
		return Stream.of(
				invalid(InvalidAccessRequestException.class, new Object[] { "source", "m" }, 422, "Invalid request",
						List.of("source")),
				invalid(InvalidSolutionException.class,
						new Object[] { List.of(new Issue("name", "INVALID_VALUE", "m1"),
								new Issue("name", "TAKEN", "m2"), new Issue("deltaType", "X", "m3")) },
						422, "Invalid solution", List.of("name", "deltaType")),
				invalid(InvalidPlateauException.class, new Object[] { "predecessorId", "m" }, 422, "Invalid plateau",
						List.of("predecessorId")),
				invalid(InvalidPlateauException.class, new Object[] { null, "m" }, 422, "Invalid plateau", List.of()),
				invalid(InvalidSolutionQueryException.class, new Object[] { "cursor" }, 400, "Invalid query",
						List.of("cursor")),
				invalid(InvalidServiceAccountException.class, new Object[] { "name", "m" }, 400, "Invalid request",
						List.of("name")),
				invalid(InvalidHistoryQueryException.class, new Object[] { "from" }, 400, "Invalid query",
						List.of("from")),
				invalid(InvalidRestoreSelectionException.class, new Object[] {}, 422, "Invalid selection",
						List.of("fields")),
				invalid(InvalidDeletionException.class, new Object[] { "id", "m" }, 422, "Invalid deletion",
						List.of("id")),
				invalid(InvalidTreeException.class, new Object[] { "m", List.of("name") }, 422,
						"Invalid navigation tree change", List.of("name")),
				invalid(InvalidTreeException.class, new Object[] { "m", List.of() }, 422,
						"Invalid navigation tree change", List.of()),
				invalid(InvalidHierarchyException.class, new Object[] { "parentId", "m" }, 422,
						"Invalid hierarchy change", List.of("parentId")));
	}

	private static Arguments invalid(Class<? extends InvalidInputException> type, Object[] arguments, int status,
			String title, List<String> fields) {
		return Arguments.of(type.getSimpleName() + " " + fields, create(type, arguments), status, title, fields);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidExceptions")
	void aFeatureExceptionOfInvalidInputKeepsItsResponse(String name, InvalidInputException exception, int status,
			String title, List<String> fields) {
		ResponseEntity<ProblemDetail> response = this.handler.invalidInput(exception);

		assertThat(response.getStatusCode().value()).isEqualTo(status);
		ProblemDetail problem = response.getBody();
		assertThat(problem.getStatus()).isEqualTo(status);
		assertThat(problem.getType().toString()).isEqualTo("urn:oea:problem:validation-failed");
		assertThat(problem.getTitle()).isEqualTo(title);
		assertThat(problem.getDetail()).isEqualTo(exception.getMessage());
		assertThat(problem.getProperties()).containsEntry("invalidFields", fields);
		if (exception instanceof InvalidSolutionException) {
			assertThat(problem.getProperties()).containsKey("errors");
			assertThat((List<?>) problem.getProperties().get("errors")).hasSize(3);
		}
		else {
			assertThat(problem.getProperties()).doesNotContainKey("errors");
		}
	}

	static Stream<Arguments> conflictExceptions() {
		return Stream.of(conflict(AccessConflictException.class, new Object[] { "m" }, "conflict", "Conflict"),
				conflict(InvalidStatusTransitionException.class, new Object[] { "invited", "active" },
						"invalid-status-transition", "Status change not allowed"),
				conflict(PasswordAlreadySetException.class, new Object[] {}, "password-already-set",
						"Password already set"),
				conflict(PasswordPolicyUnsatisfiableException.class, new Object[] { "m" },
						"password-policy-unsatisfiable", "Password policy cannot be satisfied"),
				conflict(SodConflictException.class, new Object[] {}, "sod-conflict", "Separation of duties conflict"),
				conflict(LastAdminPathException.class, new Object[] {}, "last-admin-path", "Last administration path"),
				conflict(LastSecondFactorException.class, new Object[] {}, "last-second-factor",
						"Last second factor"),
				conflict(PasskeysUnavailableException.class, new Object[] {}, "passkeys-unavailable",
						"Passkeys unavailable"),
				conflict(DiagramRendering.NotConfiguredException.class, new Object[] {}, "rendering-not-configured",
						"Rendering not configured"),
				conflict(PlateauInUseException.class, new Object[] { "p" }, "plateau-in-use", "Plateau in use"),
				conflict(PlateauNotNextException.class, new Object[] { "p" }, "plateau-not-next", "Plateau not next"),
				conflict(PlateauSolutionException.class, new Object[] {}, "plateau-solution", "Plateau solution"),
				conflict(SolutionCompletedException.class, new Object[] {}, "solution-completed",
						"Solution completed"),
				conflict(DeletedEntityException.class, new Object[] {}, "entity-deleted", "Entity deleted"),
				conflict(EntityNotDeletedException.class, new Object[] {}, "entity-not-deleted",
						"Entity not deleted"));
	}

	private static Arguments conflict(Class<? extends ConflictException> type, Object[] arguments, String problemType,
			String title) {
		return Arguments.of(type.getSimpleName(), create(type, arguments), problemType, title);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("conflictExceptions")
	void aFeatureExceptionOfConflictKeepsItsResponse(String name, ConflictException exception, String type,
			String title) {
		ResponseEntity<ProblemDetail> response = this.handler.conflict(exception);

		assertThat(response.getStatusCode().value()).isEqualTo(409);
		ProblemDetail problem = response.getBody();
		assertThat(problem.getStatus()).isEqualTo(409);
		assertThat(problem.getType().toString()).isEqualTo("urn:oea:problem:" + type);
		assertThat(problem.getTitle()).isEqualTo(title);
		assertThat(problem.getDetail()).isEqualTo(exception.getMessage());
		assertThat(problem.getProperties()).isNull();
	}

	/** The exception through its constructor of this arity that takes the arguments, whatever its visibility. */
	@SuppressWarnings("unchecked")
	private static <T> T create(Class<T> type, Object[] arguments) {
		for (Constructor<?> constructor : type.getDeclaredConstructors()) {
			Class<?>[] parameters = constructor.getParameterTypes();
			boolean fits = parameters.length == arguments.length;
			for (int i = 0; fits && i < parameters.length; i++) {
				fits = arguments[i] == null || wrapper(parameters[i]).isInstance(arguments[i]);
			}
			if (fits) {
				try {
					constructor.setAccessible(true);
					return (T) constructor.newInstance(arguments);
				}
				catch (ReflectiveOperationException ex) {
					throw new IllegalStateException(ex);
				}
			}
		}
		throw new IllegalArgumentException("no constructor of " + type + " takes " + List.of(arguments));
	}

	private static Class<?> wrapper(Class<?> type) {
		return type.isPrimitive() ? Object.class : type;
	}

}
