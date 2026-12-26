package io.oea.api.rendering;

import io.oea.api.IfMatch;
import io.oea.api.generated.RenderingApi;
import io.oea.api.generated.model.DiagramRenderingSettings;
import io.oea.api.generated.model.PlantumlServerTest;
import io.oea.api.generated.model.PlantumlSource;
import io.oea.api.generated.model.RenderingCapabilities;
import io.oea.api.generated.model.RenderingFailureReason;
import io.oea.api.generated.model.RenderingTestResult;
import io.oea.api.metamodel.MetamodelController;
import io.oea.app.diagram.collaboration.CollaborationProperties;
import io.oea.app.rendering.DiagramRendering;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.spellchecking.SpellChecking;
import io.oea.config.security.OeaAuthentication;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * The settings of the diagram rendering, the PlantUML test and the rendering endpoints (US-072, US-077;
 * design D2 of us-078-plantuml-drawio).
 */
@RestController
public class RenderingController implements RenderingApi {

	private static final MediaType SVG = MediaType.parseMediaType("image/svg+xml");

	private final DiagramRendering rendering;

	private final SpellChecking spellChecking;

	private final CollaborationProperties collaboration;

	public RenderingController(DiagramRendering rendering, SpellChecking spellChecking,
			CollaborationProperties collaboration) {
		this.collaboration = collaboration;
		this.rendering = rendering;
		this.spellChecking = spellChecking;
	}

	@Override
	public ResponseEntity<DiagramRenderingSettings> getDiagramRenderingSettings() {
		return settings(this.rendering.get());
	}

	@Override
	public ResponseEntity<DiagramRenderingSettings> updateDiagramRenderingSettings(String ifMatch,
			DiagramRenderingSettings request) {
		return settings(this.rendering.update(principal(), request.getPlantumlServerUrl(), request.getAllowedHosts(),
				request.getDrawioEditorUrl(), request.getDrawioEntitySearch(), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<RenderingTestResult> testPlantumlServer(PlantumlServerTest request) {
		DiagramRendering.TestResult result = this.rendering.testPlantuml(request.getPlantumlServerUrl(),
				request.getAllowedHosts());
		RenderingTestResult body = new RenderingTestResult(result.ok());
		if (result.reason() != null) {
			body.setReason(RenderingFailureReason.fromValue(result.reason()));
		}
		return ResponseEntity.ok(body);
	}

	@Override
	public ResponseEntity<RenderingCapabilities> getRenderingCapabilities() {
		DiagramRendering.Capabilities capabilities = this.rendering.capabilities();
		return ResponseEntity
			.ok(new RenderingCapabilities(this.collaboration.enabled(), capabilities.plantuml(), this.spellChecking.configured(),
					capabilities.drawioEditorUrl(), capabilities.drawioEntitySearch()));
	}

	@Override
	public ResponseEntity<String> renderPlantuml(PlantumlSource request) {
		return ResponseEntity.ok().contentType(SVG).body(this.rendering.renderPlantuml(request.getSource()));
	}

	private static ResponseEntity<DiagramRenderingSettings> settings(DiagramRendering.Values values) {
		return ResponseEntity.ok()
			.eTag("\"" + values.version() + "\"")
			.body(new DiagramRenderingSettings(values.plantumlServerUrl(), List.copyOf(values.allowedHosts()),
					values.drawioEditorUrl(), values.drawioEntitySearch()));
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
