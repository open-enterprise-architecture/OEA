package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.Diagrams;
import io.oea.app.entity.EntityValidator;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.core.diagram.DiagramEdgeStore;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.MetatypeRuleStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The upload of a value larger than a frame (design D13 of us-162-diagram-co-editing). */
@Service
public class CollaborationValues {

	/** The body limit of an upload in bytes. */
	public static final int MAX_BYTES = 4_194_304;

	private final Diagrams diagrams;

	private final DiagramShapeStore shapes;

	private final DiagramEdgeStore edges;

	private final EntityStore entities;

	private final MetatypeRuleStore ruleStore;

	private final PropertyAccess access;

	private final CollaborationValueTokens tokens;

	private final Clock clock;

	public CollaborationValues(Diagrams diagrams, DiagramShapeStore shapes, DiagramEdgeStore edges, EntityStore entities,
			MetatypeRuleStore ruleStore, PropertyAccess access, CollaborationValueTokens tokens, Clock clock) {
		this.diagrams = diagrams;
		this.shapes = shapes;
		this.edges = edges;
		this.entities = entities;
		this.ruleStore = ruleStore;
		this.access = access;
		this.tokens = tokens;
		this.clock = clock;
	}

	/**
	 * Checks the value and issues the token.
	 *
	 * @throws PermissionDeniedException for a principal without a person or a property it may not write (403)
	 * @throws java.util.NoSuchElementException for an unknown diagram (404)
	 * @throws InvalidCollaborationValueException for an entity no shape shows, a property not on its metatype or an invalid
	 *         value (422)
	 * @throws TooManyValueTokensException for the sixth unused token of a person (429)
	 */
	@Transactional(readOnly = true)
	public CollaborationValueTokens.Issued upload(OeaPrincipal principal, UUID diagramId, int entityId, UUID propertyDefId,
			String value) {
		if (principal.personId() == null) {
			throw new PermissionDeniedException();
		}
		this.diagrams.get(diagramId);
		boolean shown = !this.shapes.shapesOfEntity(diagramId, entityId).isEmpty()
				|| this.edges.shownConnection(diagramId, entityId);
		if (!shown) {
			throw new InvalidCollaborationValueException("entityId", "The entity is not shown by a shape or an edge of the diagram.");
		}
		EntityStore.StoredEntity entity = this.entities.find(entityId)
			.filter((found) -> !found.deleted())
			.orElseThrow(() -> new InvalidCollaborationValueException("entityId", "The entity does not exist."));
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock.withZone(ZoneOffset.UTC)));
		MetatypeRules.Mapping mapping = rules.metatype(entity.metatypeId()).mappings().get(propertyDefId);
		if (mapping == null) {
			throw new InvalidCollaborationValueException("propertyDefId", "The property is not on the metatype of the entity.");
		}
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		if (snapshot.restricted(propertyDefId)
				&& !(snapshot.connectionScoped(propertyDefId) ? snapshot.writableFor(propertyDefId, entityId)
						: snapshot.writable(propertyDefId))) {
			throw new PermissionDeniedException();
		}
		if (!EntityValidator.accepts(mapping.definition(), value, (id, metatype) -> true)) {
			throw new InvalidCollaborationValueException("value", "The value is not valid for the property.");
		}
		return this.tokens
			.issue(new CollaborationValueTokens.Binding(principal.personId(), principal.sessionId(), diagramId, entityId,
					propertyDefId), value)
			.orElseThrow(() -> new TooManyValueTokensException("A person holds at most 5 unused value tokens."));
	}

}
