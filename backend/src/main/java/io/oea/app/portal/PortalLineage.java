package io.oea.app.portal;

import io.oea.app.lineage.LineageException;
import io.oea.app.lineage.Lineages;
import io.oea.app.security.OeaPrincipal;
import org.springframework.stereotype.Service;

/**
 * The data lineage from an entity in the web portal (design D2 of us-071-portal-entity-lineage-history): the work-area
 * query without metatype filter and data object, for the entity of the path. An override read of the transformation type
 * is audited with the channel {@code portal-lineage}.
 */
@Service
public class PortalLineage {

	private final Lineages lineages;

	private final PortalReleases releases;

	PortalLineage(Lineages lineages, PortalReleases releases) {
		this.releases = releases;
		this.lineages = lineages;
	}

	/**
	 * The lineage from the entity.
	 *
	 * @throws LineageException 404 for an unknown or deleted start, 422 naming {@code id} for a connection and naming
	 *     {@code lineageModel} for an incomplete lineage model
	 */
	public Lineages.Result query(OeaPrincipal principal, int id, Lineages.Direction direction, int maxDepth) {
		this.releases.requireRepository();
		try {
			return this.lineages.query(principal, new Lineages.Query(id, direction, maxDepth, null, null),
					"portal-lineage");
		}
		catch (LineageException exception) {
			throw exception.renamed("startEntityId", "id");
		}
	}

}
