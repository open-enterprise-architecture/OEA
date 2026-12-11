package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.oea.app.continuum.AnalysisScopes;
import io.oea.app.continuum.ContinuumException;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.core.solution.PlateauContentStore;
import io.oea.core.solution.PlateauContentStore.PlannedValue;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Spec continuum/abb-coverage (requirement "Scope of the analysis") at the level of the scope and the planned values
 * (us-118-abb-coverage D2, D9): the retired set and the planned statuses of a plateau and of a solution, the 422 and
 * 400 answers of a scope, one statement for each read. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AnalysisScopesTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String STATUS = "ABB Governance Status";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@MockitoSpyBean
	private JdbcTemplate jdbc;

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private AnalysisScopes scopes;

	@Autowired
	private PlateauContentStore content;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private AnalysisFixture data;

	private Api api;

	private ContinuumFixture continuum;

	private UUID baseline;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession admin = principals.personWithIdpRole("metamodel-admin");
		TestSession kurt = principals.personWithIdpRole("enterprise-architect");
		this.continuum = new ContinuumFixture(this.api, this.jdbc, admin, kurt);
		this.continuum.importPackages();
		this.data = new AnalysisFixture(this.continuum, this.jdbc);
		this.baseline = this.data.baseline();
	}

	@Test
	void theRepositoryHasAnEmptyRetiredSetAndNoLayers() {
		AnalysisScopes.Scope scope = this.scopes.resolve(null, null);
		assertThat(scope.kind()).isEqualTo("repository");
		assertThat(scope.retired()).isEmpty();
		assertThat(scope.layers()).isEmpty();
		assertThat(scope.planned()).isFalse();
	}

	@Test
	void theBaselineIsTheRepository() {
		AnalysisScopes.Scope scope = this.scopes.resolve(this.baseline, null);
		assertThat(scope.kind()).isEqualTo("plateau");
		assertThat(scope.layers()).isEmpty();
		assertThat(scope.retired()).isEmpty();
		assertThat(scope.planned()).isFalse();
	}

	@Test
	void aTargetPlateauWithTheBasisCatalogHasItselfAsLayerAndSeesOnlyItsOwnSolutions() {
		UUID first = target("Target A", this.baseline, "catalog");
		UUID second = target("Target B", first, "catalog");
		int firstOnly = this.data.app("Retired in A");
		int secondOnly = this.data.app("Retired in B");
		this.data.retire(solution("Solution A", first), firstOnly);
		this.data.retire(solution("Solution B", second), secondOnly);
		AnalysisScopes.Scope scope = this.scopes.resolve(second, null);
		assertThat(scope.layers()).containsExactly(second);
		assertThat(scope.retired()).containsExactly(secondOnly);
	}

	@Test
	void aTargetPlateauWithTheBasisPredecessorSeesTheRetirementsOfThePredecessorButNotOfAnImplementedSolution() {
		UUID first = target("Target A", this.baseline, "catalog");
		UUID second = target("Target B", first, "predecessor");
		int active = this.data.app("Retired by active");
		int done = this.data.app("Retired by implemented");
		int own = this.data.app("Retired in B");
		this.data.retire(solution("Active A", first), active);
		this.data.retire(this.data.solution(AnalysisFixture.unique("Implemented A"), "implemented", this.baseline,
				first), done);
		this.data.retire(solution("Own B", second), own);
		AnalysisScopes.Scope scope = this.scopes.resolve(second, null);
		assertThat(scope.layers()).containsExactly(first, second);
		assertThat(scope.retired()).containsExactlyInAnyOrder(active, own);
		assertThat(scope.retired()).doesNotContain(done);
		assertThat(scope.planned()).isTrue();
	}

	@Test
	void aSolutionInProjectModeHasNoLayersAndItsOwnRetirementsOnly() {
		UUID solution = this.data.solution(AnalysisFixture.unique("Project"), "draft", null, null);
		UUID other = this.data.solution(AnalysisFixture.unique("Other project"), "draft", null, null);
		int own = this.data.app("Own");
		this.data.retire(solution, own);
		this.data.retire(other, this.data.app("Foreign"));
		AnalysisScopes.Scope scope = this.scopes.resolve(null, solution);
		assertThat(scope.kind()).isEqualTo("solution");
		assertThat(scope.layers()).isEmpty();
		assertThat(scope.ownSolutionId()).isEqualTo(solution);
		assertThat(scope.retired()).containsExactly(own);
	}

	@Test
	void aSolutionInPlateauModeSeesItsOwnAndThePredecessorsRetirementsButNotThoseOfItsPlateau() {
		UUID first = target("Target A", this.baseline, "catalog");
		UUID second = target("Target B", first, "predecessor");
		int predecessor = this.data.app("Predecessor");
		int own = this.data.app("Own");
		int sibling = this.data.app("Sibling");
		int connection = this.data.connect("Conforms To", this.data.app("Source"), this.data.abb("Some ABB", "approved"));
		this.data.retire(solution("Predecessor solution", first), predecessor);
		UUID mine = solution("Mine", second);
		this.data.retire(mine, own);
		this.data.retire(mine, connection);
		this.data.retire(solution("Sibling solution", second), sibling);
		AnalysisScopes.Scope scope = this.scopes.resolve(null, mine);
		assertThat(scope.layers()).containsExactly(first);
		assertThat(scope.retired()).containsExactlyInAnyOrder(predecessor, own, connection);
	}

	/** what the scope is: a realized plateau, an unknown one, an implemented, an archived and an unknown solution */
	@ParameterizedTest
	@CsvSource({ "realized plateau, plateauId", "unknown plateau, plateauId", "implemented solution, solutionId",
			"archived solution, solutionId", "unknown solution, solutionId" })
	void aScopeThatCannotBeAnalysedIsRejectedNamingItsParameter(String what, String field) {
		UUID plateau = null;
		UUID solution = null;
		switch (what) {
			case "realized plateau" -> plateau = this.data.plateau(AnalysisFixture.unique("Realized"), "realized", null,
					null);
			case "unknown plateau" -> plateau = UUID.randomUUID();
			case "implemented solution" -> solution = this.data.solution(AnalysisFixture.unique("Done"), "implemented",
					null, null);
			case "archived solution" -> solution = this.data.solution(AnalysisFixture.unique("Gone"), "archived", null,
					null);
			default -> solution = UUID.randomUUID();
		}
		UUID plateauId = plateau;
		UUID solutionId = solution;
		assertThatThrownBy(() -> this.scopes.resolve(plateauId, solutionId)).isInstanceOfSatisfying(
				ContinuumException.class, (ex) -> {
					assertThat(ex.getReason()).isEqualTo(ContinuumException.Reason.INVALID);
					assertThat(ex.getInvalidFields()).containsExactly(field);
				});
	}

	@ParameterizedTest
	@CsvSource({ "draft", "proposed", "approved", "in-progress" })
	void everyOpenStatusOfASolutionIsAccepted(String status) {
		UUID solution = this.data.solution(AnalysisFixture.unique("Open " + status), status, null, null);
		assertThat(this.scopes.resolve(null, solution).kind()).isEqualTo("solution");
	}

	@Test
	void bothParametersAreRejectedAs400() {
		assertThatThrownBy(() -> this.scopes.resolve(this.baseline, UUID.randomUUID())).isInstanceOfSatisfying(
				ContinuumException.class,
				(ex) -> assertThat(ex.getReason()).isEqualTo(ContinuumException.Reason.INVALID_REQUEST));
	}

	@Test
	void theRetiredSetAndThePlannedValuesAreOneStatementEach() {
		UUID plateau = target("Target", this.baseline, "catalog");
		UUID solution = solution("Solution", plateau);
		int abb = this.data.abb("Planned", "proposed");
		this.data.retire(solution, this.data.app("Retired"));
		this.data.modifyEnum(solution, abb, STATUS, "approved");
		UUID property = UUID.fromString(this.continuum.property(STATUS));
		Mockito.clearInvocations(this.jdbc);
		this.content.retiredIn(List.of(plateau), null);
		assertThat(queries()).isOne();
		Mockito.clearInvocations(this.jdbc);
		this.content.plannedValues(List.of(plateau), null, List.of(property));
		assertThat(queries()).isOne();
	}

	// planned values

	@Test
	void aStatusChangedByADeltaOfThePlateauOfAPredecessorPlateauAndOfTheSolutionItselfIsPlanned() {
		UUID first = target("Target A", this.baseline, "catalog");
		UUID second = target("Target B", first, "predecessor");
		int ofSecond = this.data.abb("Of second", "proposed");
		int ofFirst = this.data.abb("Of first", "proposed");
		int ofOwn = this.data.abb("Of own", "proposed");
		this.data.modifyEnum(solution("Second", second), ofSecond, STATUS, "approved");
		this.data.modifyEnum(solution("First", first), ofFirst, STATUS, "approved");
		UUID own = solution("Own", second);
		this.data.modifyEnum(own, ofOwn, STATUS, "deprecated");
		AnalysisScopes.Scope plateau = this.scopes.resolve(second, null);
		assertThat(planned(plateau)).containsExactlyInAnyOrder(entry(ofSecond, "approved"), entry(ofFirst, "approved"),
				entry(ofOwn, "deprecated"));
		AnalysisScopes.Scope solution = this.scopes.resolve(null, own);
		assertThat(planned(solution)).containsExactlyInAnyOrder(entry(ofFirst, "approved"),
				entry(ofOwn, "deprecated"));
	}

	@Test
	void twoDeltasOnTheSameStatusTheLaterLayerWinsThenTheLastChange() {
		UUID first = target("Target A", this.baseline, "catalog");
		UUID second = target("Target B", first, "predecessor");
		int abb = this.data.abb("Contested", "proposed");
		int sameLayer = this.data.abb("Same layer", "proposed");
		this.data.modifyEnum(solution("In first", first), abb, STATUS, "deprecated");
		this.data.modifyEnum(solution("In second", second), abb, STATUS, "approved");
		Instant now = Instant.now();
		this.data.modifyEnum(solution("Early", second), sameLayer, STATUS, "approved", now.minusSeconds(60));
		this.data.modifyEnum(solution("Late", second), sameLayer, STATUS, "deprecated", now);
		assertThat(planned(this.scopes.resolve(second, null))).containsExactlyInAnyOrder(entry(abb, "approved"),
				entry(sameLayer, "deprecated"));
	}

	@Test
	void aRemovedStatusIsPlannedAsNoneAndTheDeltaOfAnotherSolutionOrAnImplementedOneDoesNotApply() {
		UUID plateau = target("Target", this.baseline, "catalog");
		UUID mine = solution("Mine", plateau);
		int removed = this.data.abb("Removed", "approved");
		int foreign = this.data.abb("Foreign", "proposed");
		int done = this.data.abb("Done", "proposed");
		this.data.modifyEnum(mine, removed, STATUS, null);
		this.data.modifyEnum(solution("Sibling", plateau), foreign, STATUS, "approved");
		this.data.modifyEnum(this.data.solution(AnalysisFixture.unique("Implemented"), "implemented", this.baseline,
				plateau), done, STATUS, "approved");
		List<PlannedValue> own = planned(this.scopes.resolve(null, mine));
		assertThat(own).containsExactly(entry(removed, null));
		assertThat(planned(this.scopes.resolve(plateau, null))).containsExactlyInAnyOrder(entry(removed, null),
				entry(foreign, "approved"));
	}

	@Test
	void withoutLayersOrSolutionThereAreNoPlannedValues() {
		assertThat(planned(this.scopes.resolve(null, null))).isEmpty();
		assertThat(planned(this.scopes.resolve(this.baseline, null))).isEmpty();
	}

	// helpers

	private UUID target(String name, UUID succeeds, String basis) {
		return this.data.plateau(AnalysisFixture.unique(name), "target", succeeds, basis);
	}

	private UUID solution(String name, UUID plateau) {
		return this.data.solution(AnalysisFixture.unique(name), "approved", this.baseline, plateau);
	}

	private List<PlannedValue> planned(AnalysisScopes.Scope scope) {
		return this.content.plannedValues(scope.layers(), scope.ownSolutionId(),
				List.of(UUID.fromString(this.continuum.property(STATUS))));
	}

	private PlannedValue entry(int entity, String value) {
		return new PlannedValue(entity, UUID.fromString(this.continuum.property(STATUS)), value);
	}

	private long queries() {
		return Mockito.mockingDetails(this.jdbc)
			.getInvocations()
			.stream()
			.filter((call) -> call.getMethod().getName().startsWith("query")
					&& "PlateauContentStore.java".equals(call.getLocation().getSourceFile()))
			.count();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-analysis-scopes").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
