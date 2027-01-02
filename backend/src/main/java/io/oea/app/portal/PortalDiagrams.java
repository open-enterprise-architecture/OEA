package io.oea.app.portal;

import io.oea.app.diagram.Diagrams;
import io.oea.app.diagramview.DiagramViews;
import io.oea.app.security.OeaPrincipal;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The diagrams of the web portal (US-187) and the view of one, also for the OEA diagrams embedded in the documentation
 * (design D2 of us-071-portal-entity-documentation): the view of the work area with the property visibility of the reader. Shapes of
 * deleted entities and edges of deleted connections are left out, nothing is audited. The notes are part of it only while
 * they are released (change us-186-portal-release).
 */
@Service
public class PortalDiagrams {

	private final DiagramViews views;

	private final Diagrams diagrams;

	private final PortalReleases releases;

	PortalDiagrams(DiagramViews views, Diagrams diagrams, PortalReleases releases) {
		this.diagrams = diagrams;
		this.releases = releases;
		this.views = views;
	}

	/** A diagram of the list, without a person. */
	public record Summary(UUID id, String name, String description, String viewpointName) {
	}

	/** One page of the diagrams, with the total of all pages. */
	public record Page(List<Summary> items, int page, int pageSize, long totalElements, int totalPages) {
	}

	/** The diagrams that are not deleted, by name regardless of case; none while the repository is not released. */
	public Page list(int page, int pageSize) {
		if (!this.releases.repository()) {
			return new Page(List.of(), page, pageSize, 0, 0);
		}
		Diagrams.Page result = this.diagrams.list(new Diagrams.Query(null, page, pageSize, null), false);
		return new Page(result.items()
			.stream()
			.map((diagram) -> new Summary(diagram.id(), diagram.name(), diagram.description(),
					diagram.viewpoint().name()))
			.toList(), page, pageSize, result.totalElements(), result.totalPages());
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
