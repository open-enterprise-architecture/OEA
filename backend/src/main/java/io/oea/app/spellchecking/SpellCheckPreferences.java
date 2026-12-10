package io.oea.app.spellchecking;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.core.access.PersonStore;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The spell checking preferences of a person (design D8 of us-082-spell-checking): the check on or off, the style
 * hints and a language override ({@code null} follows the language of the user interface). Not audited: the
 * setting is not security-relevant, like the language of the user interface.
 */
@Service
public class SpellCheckPreferences {

	/** The languages of the check. */
	public static final Set<String> LANGUAGES = Set.of("en-US", "en-GB", "de-DE", "de-AT", "de-CH", "fr", "it");

	/** The defaults: on, style hints shown, the language follows the user interface. */
	public static final Values DEFAULTS = new Values(true, true, null);

	private final PersonStore persons;

	public SpellCheckPreferences(PersonStore persons) {
		this.persons = persons;
	}

	/** The preferences; {@code language} is {@code null} without an override. */
	public record Values(boolean enabled, boolean styleHints, String language) {
	}

	/** The preferences of the principal; the defaults for a principal without a person. */
	@Transactional(readOnly = true)
	public Values get(OeaPrincipal principal) {
		if (principal.personId() == null) {
			return DEFAULTS;
		}
		return this.persons.spellChecking(principal.personId())
			.map((stored) -> new Values(stored.enabled(), stored.styleHints(), stored.language()))
			.orElse(DEFAULTS);
	}

	/**
	 * Replaces the preferences of the calling person.
	 * @throws PermissionDeniedException for the system admin account and for service accounts
	 */
	@Transactional
	public void update(OeaPrincipal principal, Values values) {
		if (values.language() != null && !LANGUAGES.contains(values.language())) {
			throw new IllegalArgumentException("unsupported language " + values.language());
		}
		if (principal.personId() == null || this.persons.updateSpellChecking(principal.personId(), values.enabled(),
				values.styleHints(), values.language()) == 0) {
			throw new PermissionDeniedException();
		}
	}

}
