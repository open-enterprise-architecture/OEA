package io.oea.app.portal;

import io.oea.app.diagramview.DiagramViews;
import io.oea.app.security.OeaPrincipal;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The diagram view for the OEA diagrams embedded in the documentation of the web portal (design D2 of
 * us-071-portal-entity-documentation): the view of the work area with the property visibility of the reader. Shapes of
 * deleted entities and edges of deleted connections are left out, nothing is audited. The notes are part of it only while
 * they are released (change us-186-portal-release).
 */
@Service
public class PortalDiagrams {

	private final DiagramViews views;

	private final PortalReleases releases;

	PortalDiagrams(DiagramViews views, PortalReleases releases) {
		this.releases = releases;
		this.views = views;
	}

	/**
	 * The view of a diagram of the repository.
	 *
	 * @throws NoSuchElementException for an unknown or a deleted diagram (404)
	 */
	public DiagramViews.View view(OeaPrincipal principal, UUID id) {
		this.releases.requireRepository();
		DiagramViews.View view = this.views.view(principal, id);
		return this.releases.notes() ? view : view.withoutNotes();
	}

}
