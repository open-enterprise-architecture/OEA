package io.oea.steps.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.catalog.CatalogSteps;
import io.oea.testsupport.live.SseClient;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/platform/live-views.feature (US-167): an open event stream of the viewer on the shared
 * instance with the starter package, and the writes of the architect.
 */
public class LiveViewsSteps {

	private SseClient stream;

	private SseClient secondStream;

	private String second;

	private Instant wrote;

	private String name;

	@Given("the viewer has an open event stream")
	public void streamOpen() throws Exception {
		int port = URI.create(instance().oidc().url()).getPort();
		this.stream = SseClient.open(port, instance().viewer().token(), Map.of());
		assertThat(this.stream.status()).isEqualTo(200);
		// the first batch of a previous scenario may still be on its way
		Thread.sleep(800);
		while (this.stream.next(null, Duration.ofMillis(100)) != null) {
			// drained
		}
	}

	@After("@US-167")
	public void closeStream() {
		if (this.stream != null) {
			this.stream.close();
		}
		if (this.secondStream != null) {
			this.secondStream.close();
			this.secondStream = null;
		}
	}

	@When("the architect creates the application component {string}")
	public void architectCreates(String name) throws Exception {
		this.name = name;
		this.wrote = Instant.now();
		HttpResponse<String> response = create(instance().architect(), name);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
	}

	@When("the viewer tries to create the application component {string}")
	public void viewerCreates(String name) throws Exception {
		HttpResponse<String> response = create(instance().viewer(), name);
		assertThat(response.statusCode()).isEqualTo(403);
	}

	@When("the architect creates a shared catalog")
	public void sharedCatalog() throws Exception {
		catalog("instance");
	}

	@When("the architect creates a shared dashboard")
	public void sharedDashboard() throws Exception {
		dashboard("instance");
	}

	@When("the architect creates a personal dashboard")
	public void personalDashboard() throws Exception {
		dashboard("personal");
	}

	@Given("a second session of the viewer has an open event stream")
	public void secondStream() throws Exception {
		// a session of its own: the shared session of the viewer must stay valid for the other scenarios
		this.second = instance().oidc().login("dev-viewer").sessionToken();
		assertThat(this.second).isNotNull();
		this.secondStream = SseClient.open(URI.create(instance().oidc().url()).getPort(), this.second, Map.of());
		assertThat(this.secondStream.status()).isEqualTo(200);
	}

	@When("that session is revoked")
	public void revoke() throws Exception {
		instance().oidc()
			.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE token_hash = sha256(convert_to('"
					+ this.second + "', 'UTF8'))");
	}

	@Then("the stream of the viewer announces the entity and its entity type within 2 seconds")
	public void announcesEntity() throws Exception {
		SseClient.Received received = this.stream.next("changes", Duration.ofSeconds(5));
		assertThat(received).as("an announcement").isNotNull();
		assertThat(Duration.between(this.wrote, received.at())).isLessThan(Duration.ofSeconds(2));
		JsonNode entity = received.event().path("entities").get(0);
		assertThat(entity.path("id").asInt()).isPositive();
		assertThat(entity.path("metatypeId").asString()).isEqualTo(
				instance().oidc().single("SELECT id::text FROM metatypes WHERE name = 'Application Component'"));
		this.wrote = null;
		this.lastEvent = received.event().toString();
	}

	private String lastEvent;

	@Then("the announcement contains neither the name {string} nor any value")
	public void containsNothing(String name) {
		assertThat(this.lastEvent).doesNotContain(name).doesNotContain("description").doesNotContain("value");
	}

	@Then("the stream of the viewer announces the catalog")
	public void announcesCatalog() throws Exception {
		SseClient.Received received = this.stream.next("changes", Duration.ofSeconds(5));
		assertThat(received).isNotNull();
		assertThat(received.event().path("catalogs")).hasSize(1);
	}

	@Then("the stream of the viewer announces the dashboard")
	public void announcesDashboard() throws Exception {
		SseClient.Received received = this.stream.next("changes", Duration.ofSeconds(5));
		assertThat(received).isNotNull();
		assertThat(received.event().path("dashboards")).hasSize(1);
	}

	@Then("the stream of the viewer announces nothing")
	public void announcesNothing() throws Exception {
		assertThat(this.stream.next("changes", Duration.ofSeconds(2))).isNull();
	}

	@Then("the second stream receives {string} and closes within {int} seconds")
	public void receivesAndCloses(String type, int seconds) throws Exception {
		assertThat(this.secondStream.next(type, Duration.ofSeconds(seconds))).isNotNull();
		assertThat(this.secondStream.ended(Duration.ofSeconds(seconds))).isTrue();
	}

	private HttpResponse<String> create(RepositoryInstance.Session session, String name) throws Exception {
		String body = "{\"entities\":[{\"name\":\"" + name + "\",\"externalId\":\"live:" + UUID.randomUUID()
				+ "\",\"metatypeId\":\"" + instance().oidc()
					.single("SELECT id::text FROM metatypes WHERE name = 'Application Component'")
				+ "\"}]}";
		return instance().post("/api/v1/entities/batch", body, session, Map.of());
	}

	private void catalog(String scope) throws Exception {
		HttpResponse<String> response = instance().post("/api/v1/catalogs", "{\"name\":\"Live " + UUID.randomUUID()
				+ "\",\"primaryMetatypeId\":\"" + instance().oidc()
					.single("SELECT id::text FROM metatypes WHERE name = 'Application Component'")
				+ "\",\"scope\":\"" + scope + "\"}", instance().architect(), Map.of());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
	}

	private void dashboard(String scope) throws Exception {
		HttpResponse<String> response = instance().post("/api/v1/dashboards",
				"{\"name\":\"Live " + UUID.randomUUID() + "\",\"scope\":\"" + scope + "\"}", instance().architect(),
				Map.of());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		JsonMapper.shared().readTree(response.body());
	}

	private static RepositoryInstance instance() {
		return CatalogSteps.shared();
	}

}
