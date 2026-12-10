package io.oea.api.spellchecking;

import io.oea.api.IfMatch;
import io.oea.api.generated.SpellCheckingApi;
import io.oea.api.generated.model.LanguageToolServerTest;
import io.oea.api.generated.model.RenderingFailureReason;
import io.oea.api.generated.model.RenderingTestResult;
import io.oea.api.generated.model.SpellCheckMatch;
import io.oea.api.generated.model.SpellCheckRequest;
import io.oea.api.generated.model.SpellCheckResult;
import io.oea.api.generated.model.SpellCheckingSettings;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.spellchecking.SpellChecking;
import io.oea.config.security.OeaAuthentication;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * The settings of the spell checking, the test of a LanguageTool server and the check of a text (US-082; design
 * D1 and D2 of us-082-spell-checking).
 */
@RestController
public class SpellCheckingController implements SpellCheckingApi {

	private final SpellChecking spellChecking;

	public SpellCheckingController(SpellChecking spellChecking) {
		this.spellChecking = spellChecking;
	}

	@Override
	public ResponseEntity<SpellCheckingSettings> getSpellCheckingSettings() {
		return settings(this.spellChecking.get());
	}

	@Override
	public ResponseEntity<SpellCheckingSettings> updateSpellCheckingSettings(String ifMatch,
			SpellCheckingSettings request) {
		return settings(this.spellChecking.update(principal(), request.getLanguageToolUrl(), request.getAllowedHosts(),
				IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<RenderingTestResult> testLanguageToolServer(LanguageToolServerTest request) {
		SpellChecking.TestResult result = this.spellChecking.test(request.getLanguageToolUrl(),
				request.getAllowedHosts());
		RenderingTestResult body = new RenderingTestResult(result.ok());
		if (result.reason() != null) {
			body.setReason(RenderingFailureReason.fromValue(result.reason()));
		}
		return ResponseEntity.ok(body);
	}

	@Override
	public ResponseEntity<SpellCheckResult> checkSpelling(SpellCheckRequest request) {
		List<SpellCheckMatch> matches = this.spellChecking.check(request.getText(), request.getLanguage().getValue())
			.stream()
			.map((match) -> new SpellCheckMatch(match.offset(), match.length(),
					SpellCheckMatch.CategoryEnum.fromValue(match.category()), match.message(), match.suggestions()))
			.toList();
		return ResponseEntity.ok(new SpellCheckResult(matches));
	}

	private static ResponseEntity<SpellCheckingSettings> settings(SpellChecking.Values values) {
		return ResponseEntity.ok()
			.eTag("\"" + values.version() + "\"")
			.body(new SpellCheckingSettings(values.languageToolUrl(), List.copyOf(values.allowedHosts())));
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
