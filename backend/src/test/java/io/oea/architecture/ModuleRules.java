package io.oea.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;

/**
 * Module boundaries of ADR-051 for presence (design D4 of us-168): {@code app/presence} owns no table and reads through
 * the features, so it depends neither on {@code core} nor on {@code app/diagram}; the diagram and every other feature
 * do not depend on it. Parameterized by the root package so the rules can also be checked against fixtures.
 */
final class ModuleRules {

	private ModuleRules() {
	}

	static ArchRule presenceNotOnCore(String root) {
		return noClasses().that()
			.resideInAPackage(root + ".app.presence..")
			.should()
			.dependOnClassesThat()
			.resideInAPackage(root + ".core..")
			.because("ADR-051: presence owns no table; it asks the features");
	}

	static ArchRule presenceNotOnDiagram(String root) {
		return noClasses().that()
			.resideInAPackage(root + ".app.presence..")
			.should()
			.dependOnClassesThat()
			.resideInAPackage(root + ".app.diagram..")
			.because("ADR-051: the two sessions share only app/shared");
	}

	static ArchRule diagramNotOnPresence(String root) {
		return noClasses().that()
			.resideInAPackage(root + ".app.diagram..")
			.should()
			.dependOnClassesThat()
			.resideInAPackage(root + ".app.presence..")
			.because("ADR-051: the two sessions share only app/shared");
	}

	static ArchRule noFeatureOnPresence(String root) {
		return noClasses().that()
			.resideInAPackage(root + ".app..")
			.and()
			.resideOutsideOfPackage(root + ".app.presence..")
			.should()
			.dependOnClassesThat()
			.resideInAPackage(root + ".app.presence..")
			.because("ADR-051: presence combines the features and is used by api only");
	}

}
