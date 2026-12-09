package io.oea.app.metamodel;

import io.oea.app.security.OeaPrincipal;
import io.oea.core.metamodel.MetatypeStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether the search for entity mentions in a solution document offers the proposed entities of a metatype
 * (design D5 of us-073-entity-mentions; US-073, owner decision 2026-12-07). A setting like the one of
 * {@link ParallelChangeSettings}: for every scope, also while the metamodel is locked, kept by a re-import and not
 * inherited; unlike it, only for element metatypes.
 */
@Service
public class MentionSettings {

	private final MetatypeStore metatypes;

	private final MetamodelEffects effects;

	private final MetamodelAudit audit;

	private final MetamodelVersions versions;

	public MentionSettings(MetatypeStore metatypes, MetamodelEffects effects, MetamodelAudit audit,
			MetamodelVersions versions) {
		this.metatypes = metatypes;
		this.effects = effects;
		this.audit = audit;
		this.versions = versions;
	}

	/**
	 * Sets the value for an element metatype, raises its version and audits
	 * {@code metamodel.metatype-mention-before-go-live-changed}.
	 *
	 * @throws NoSuchElementException for an unknown metatype (404)
	 * @throws MetamodelChangeException naming {@code mentionableBeforeGoLive} for a connection metatype (422)
	 */
	@Transactional
	public void update(OeaPrincipal principal, UUID metatypeId, boolean mentionable, Long expectedVersion) {
		this.effects.lock();
		this.versions.check(MetamodelVersions.Element.METATYPE, metatypeId, expectedVersion);
		Boolean before = this.metatypes.mentionableBeforeGoLive(metatypeId)
			.orElseThrow(() -> new NoSuchElementException("no metatype " + metatypeId));
		if (this.metatypes.isConnection(metatypeId).orElse(false)) {
			throw MetamodelChangeException.invalid("mentionableBeforeGoLive",
					"Only an element metatype can be mentionable before the go-live.");
		}
		this.metatypes.setMentionableBeforeGoLive(metatypeId, mentionable);
		this.versions.increment(MetamodelVersions.Element.METATYPE, metatypeId);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("before", before);
		details.put("after", mentionable);
		this.audit.changed("metamodel.metatype-mention-before-go-live-changed", principal, "metatype", metatypeId,
				details);
	}

}
