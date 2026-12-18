package io.oea.app.diagram.collaboration;

import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

/** Closes the versions of an author when its last connection to the diagram ended (design D7 of us-162-diagram-co-editing). */
@Component
class VersionCloser {

	private final PresenceRegistry registry;

	private final DiagramVersions versions;

	VersionCloser(PresenceRegistry registry, DiagramVersions versions) {
		this.registry = registry;
		this.versions = versions;
	}

	@PostConstruct
	void register() {
		this.registry.onAuthorLeft(this.versions::left);
	}

}
