package io.oea.app.portal;

import io.oea.app.entitydetails.EntityViews;
import io.oea.app.security.OeaPrincipal;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * One entity and its connections in the web portal (design D2 of us-071-portal-entity-view): the entity views with the
 * visibility of the reader, fixed to the current state of the repository. A deleted entity answers 404 to everyone,
 * also to holders of {@code entity:restore}; the check comes before any value is read, so that a 404 audits nothing.
 */
@Service
public class PortalEntities {

	private final EntityViews views;

	PortalEntities(EntityViews views) {
		this.views = views;
	}

	/**
	 * The details of the entity; a value the reader may not read is redacted.
	 *
	 * @throws NoSuchElementException for an unknown or a deleted entity (404)
	 */
	public EntityViews.Details details(OeaPrincipal principal, int id) {
		return this.views.details(principal, id, EntityViews.Reach.PORTAL);
	}

	/**
	 * One page of the active connections of the entity of one metatype and direction.
	 *
	 * @throws NoSuchElementException for an unknown or a deleted entity (404)
	 */
	public EntityViews.ConnectionPage connections(OeaPrincipal principal, int id, UUID metatypeId, boolean outgoing,
			int page, int pageSize, String cursor) {
		return this.views.connections(principal, id, metatypeId, outgoing, page, pageSize, cursor,
				EntityViews.Reach.PORTAL);
	}

}
