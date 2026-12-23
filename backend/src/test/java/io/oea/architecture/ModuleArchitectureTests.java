package io.oea.architecture;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;

/** Module boundaries of presence (ADR-051, design D4 of us-168), each rule with a violating fixture. */
class ModuleArchitectureTests {

	private static final String FIXTURES = "io.oea.architecture.fixtures.modules";

	static Stream<Arguments> rules() {
		return Stream.of(rule(ModuleRules::presenceNotOnCore, "PresenceUsingCore"),
				rule(ModuleRules::presenceNotOnDiagram, "PresenceUsingDiagram"),
				rule(ModuleRules::diagramNotOnPresence, "DiagramUsingPresence"),
				rule(ModuleRules::noFeatureOnPresence, "SolutionUsingPresence"));
	}

	private static Arguments rule(Function<String, ArchRule> rule, String violator) {
		return Arguments.of(rule, violator);
	}

	@ParameterizedTest
	@MethodSource("rules")
	void productionCodeKeepsTheModuleBoundaries(Function<String, ArchRule> rule, String violator) {
		JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("io.oea");
		rule.apply("io.oea").check(classes);
	}

	@ParameterizedTest
	@MethodSource("rules")
	void theRuleNamesOnlyItsViolator(Function<String, ArchRule> rule, String violator) {
		JavaClasses fixtures = new ClassFileImporter().importPackages(FIXTURES);
		assertThatExceptionOfType(AssertionError.class).isThrownBy(() -> rule.apply(FIXTURES).check(fixtures))
			.withMessageContaining(violator);
	}

	@Test
	void theCleanFixtureClassesAreNotNamed() {
		JavaClasses fixtures = new ClassFileImporter().importPackages(FIXTURES);
		assertThatExceptionOfType(AssertionError.class)
			.isThrownBy(() -> ModuleRules.presenceNotOnCore(FIXTURES).check(fixtures))
			.withMessageNotContaining("PresenceFeature")
			.withMessageNotContaining("PresenceUsingDiagram");
	}

}
