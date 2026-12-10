package io.oea.app.portal;

import io.oea.app.documentation.EntityDocumentation;
import io.oea.app.entitydetails.EntityViews;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.solution.EntityMentions;
import java.util.List;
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

	private final EntityDocumentation documentation;

	private final EntityMentions mentions;

	PortalEntities(EntityViews views, EntityDocumentation documentation, EntityMentions mentions) {
		this.views = views;
		this.documentation = documentation;
		this.mentions = mentions;
	}

	/**
	 * The documents of the entity in the current state; the caller drops the offered collections.
	 *
	 * @throws NoSuchElementException for an unknown or a deleted entity (404)
	 */
	public EntityDocumentation.DocumentList documents(int id, String locale) {
		return this.documentation.list(id, locale);
	}

	/**
	 * One document of the entity; the caller drops the templates and the revising solutions.
	 *
	 * @throws NoSuchElementException for an unknown entity, document or a deleted entity (404)
	 */
	public EntityDocumentation.Document document(int id, UUID collectionId, String locale) {
		return this.documentation.get(id, collectionId, locale);
	}

	/**
	 * One chapter with its content.
	 *
	 * @throws NoSuchElementException for an unknown chapter, one of another document or a deleted entity (404)
	 */
	public EntityDocumentation.Chapter chapter(int id, UUID collectionId, UUID chapterId, String locale) {
		return this.documentation.chapter(id, collectionId, chapterId, locale);
	}

	/**
	 * The names of the mentioned entities in the repository, never in a solution: only active entities and deltas
	 * that have gone live resolve.
	 */
	public EntityMentions.Names names(List<Integer> ids, List<UUID> deltaIds) {
		return this.mentions.resolve(ids, deltaIds, null);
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
