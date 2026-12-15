package io.oea.api.catalog;

import io.oea.app.entity.ContinuumNotices;
import io.oea.app.entity.EntityBlocks;
import io.oea.app.security.OeaPrincipal;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The markers of a catalog page that are computed per page and not stored: the open issues of
 * solutions (US-153 AC5) and the use of a prohibited product (US-108 AC2, design D1 of
 * us-108-sbb-governance-protection) and the deviation from the TRM standard (US-116 AC1, design D5 of
 * us-115-trm-categories). Shared by the catalog, the portal catalog and the table
 * widgets of the dashboards, so that all answer alike.
 */
@Component
public class CatalogMarks {

	private final EntityBlocks blocks;

	private final ContinuumNotices notices;

	public CatalogMarks(EntityBlocks blocks, ContinuumNotices notices) {
		this.blocks = blocks;
		this.notices = notices;
	}

	/** The markers as the principal reads them. */
	public Marks of(OeaPrincipal principal) {
		return new Marks() {
			@Override
			public Set<Integer> blocked(Collection<Integer> entityIds) {
				return CatalogMarks.this.blocks.blocked(entityIds);
			}

			@Override
			public Set<Integer> prohibitedProductInUse(Collection<Integer> entityIds) {
				return CatalogMarks.this.notices.prohibited(principal, entityIds).keySet().stream()
					.collect(Collectors.toSet());
			}

			@Override
			public Set<Integer> trmDeviation(Collection<Integer> entityIds) {
				return CatalogMarks.this.notices.trmDeviation(entityIds).keySet();
			}
		};
	}

	/** The markers of the entities of one page, for one reader. */
	public interface Marks {

		/** The entities among these that have an open issue of a solution. */
		Set<Integer> blocked(Collection<Integer> entityIds);

		/** The entities among these that use a prohibited product the reader may see. */
		Set<Integer> prohibitedProductInUse(Collection<Integer> entityIds);

		/** The entities among these that deviate from the TRM standard (US-116 AC1). */
		Set<Integer> trmDeviation(Collection<Integer> entityIds);

	}

}
