package io.oea.api.visibility;

import io.oea.api.IfMatch;
import io.oea.api.generated.VisibilityApi;
import io.oea.api.generated.model.HistoryVisibility;
import io.oea.api.generated.model.HistoryVisibilityEntry;
import io.oea.api.generated.model.HistoryVisibilityUpdate;
import io.oea.api.generated.model.PersonMetatype;
import io.oea.api.generated.model.PropertyVisibilityEntry;
import io.oea.api.generated.model.PropertyVisibilityOverride;
import io.oea.api.generated.model.PropertyVisibilityOverrideUpdate;
import io.oea.app.metamodel.HistoryVisibility.Entry;
import io.oea.app.metamodel.PersonMetatypes;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.metamodel.VisibilityOverride;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Who sees and writes property values and the change history: the property visibility
 * (us-124), its override roles, the person metatype and link mapping and the history visibility
 * (us-098-entity-history D3). Split from the former {@code AdminController} by the change
 * api-admin-tag-split (issue #271).
 */
@RestController
public class VisibilityController implements VisibilityApi {

	private final PropertyVisibility visibility;

	private final PersonMetatypes personMetatypes;

	private final io.oea.app.metamodel.PersonLinkMappings linkMappings;

	private final VisibilityOverride override;

	private final io.oea.app.metamodel.HistoryVisibility historyVisibility;

	public VisibilityController(PropertyVisibility visibility, PersonMetatypes personMetatypes,
			VisibilityOverride override, io.oea.app.metamodel.HistoryVisibility historyVisibility,
			io.oea.app.metamodel.PersonLinkMappings linkMappings) {
		this.linkMappings = linkMappings;
		this.historyVisibility = historyVisibility;
		this.personMetatypes = personMetatypes;
		this.override = override;
		this.visibility = visibility;
	}

	@Override
	public ResponseEntity<PersonMetatype> getPersonMetatype() {
		return versioned(personMetatype(this.personMetatypes.get()));
	}

	@Override
	public ResponseEntity<PersonMetatype> setPersonMetatype(String ifMatch, PersonMetatype request) {
		return versioned(personMetatype(
				this.personMetatypes.set(principal(), request.getMetatypeId(), IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<PropertyVisibilityOverride> getPropertyVisibilityOverride() {
		return versioned(override(this.override.config()));
	}

	private static PropertyVisibilityOverride override(VisibilityOverride.Config config) {
		return new PropertyVisibilityOverride().roles(new LinkedHashSet<>(config.roles())).version(config.version());
	}

	@Override
	public ResponseEntity<PropertyVisibilityOverride> updatePropertyVisibilityOverride(String ifMatch,
			PropertyVisibilityOverrideUpdate request) {
		return versioned(override(this.override.set(principal(),
				(request.getRoles() != null) ? request.getRoles() : java.util.Set.of(),
				IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<HistoryVisibility> getHistoryVisibility() {
		return versioned(historyVisibility(this.historyVisibility.config()));
	}

	@Override
	public ResponseEntity<HistoryVisibility> updateHistoryVisibility(String ifMatch, HistoryVisibilityUpdate request) {
		return versioned(historyVisibility(this.historyVisibility.update(principal(),
				request.getEntries()
					.stream()
					.map((entry) -> new Entry(entry.getRoleId(), entry.getMetatypeId(), entry.getMode()))
					.toList(),
				IfMatch.expectedVersion(ifMatch))));
	}

	private static HistoryVisibility historyVisibility(io.oea.app.metamodel.HistoryVisibility.Config config) {
		return new HistoryVisibility().entries(config.entries()
			.stream()
			.map((entry) -> new HistoryVisibilityEntry().roleId(entry.roleId())
				.metatypeId(entry.metatypeId())
				.mode(HistoryVisibilityEntry.ModeEnum.fromValue(entry.mode())))
			.toList()).version(config.version());
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.PersonLinkMapping> getPersonLinkMapping() {
		return versioned(linkMapping(this.linkMappings.get()));
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.PersonLinkMapping> updatePersonLinkMapping(String ifMatch,
			io.oea.api.generated.model.PersonLinkMapping request) {
		return versioned(linkMapping(this.linkMappings.set(principal(), request.getPropertyDefId(),
				(request.getAccountAttribute() != null) ? request.getAccountAttribute().getValue() : null,
				IfMatch.expectedVersion(ifMatch))));
	}

	private static io.oea.api.generated.model.PersonLinkMapping linkMapping(
			io.oea.app.metamodel.PersonLinkMappings.View view) {
		return new io.oea.api.generated.model.PersonLinkMapping(view.propertyDefId(),
				(view.accountAttribute() != null)
						? io.oea.api.generated.model.PersonLinkMapping.AccountAttributeEnum
							.fromValue(view.accountAttribute())
						: null)
			.propertyName(view.propertyName())
			.version(view.version());
	}

	private static PersonMetatype personMetatype(PersonMetatypes.View view) {
		return new PersonMetatype(view.metatypeId()).metatypeName(view.metatypeName()).version(view.version());
	}

	@Override
	public ResponseEntity<List<PropertyVisibilityEntry>> getPropertyVisibility() {
		return visibilityEntries(this.visibility.listing());
	}

	@Override
	public ResponseEntity<List<PropertyVisibilityEntry>> updatePropertyVisibility(String ifMatch,
			List<PropertyVisibilityEntry> entries) {
		List<PropertyVisibility.Change> changes = entries.stream()
			.map((entry) -> new PropertyVisibility.Change(entry.getPropertyDefId(),
					(entry.getVisibilityMode() != null) ? entry.getVisibilityMode().getValue() : null,
					(entry.getReadRoles() != null) ? List.copyOf(entry.getReadRoles()) : List.of(),
					(entry.getWriteRoles() != null) ? List.copyOf(entry.getWriteRoles()) : List.of(),
					entry.getScopingConnectionType()))
			.toList();
		return visibilityEntries(this.visibility.update(principal(), changes, IfMatch.expectedVersion(ifMatch)));
	}

	/** The entries as the body and the version of the configuration as the {@code ETag}. */
	private static ResponseEntity<List<PropertyVisibilityEntry>> visibilityEntries(PropertyVisibility.Listing listing) {
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(listing.version()))
			.body(listing.entries().stream().map(VisibilityController::visibilityEntry).toList());
	}

	private static <T> ResponseEntity<T> versioned(T body) {
		int version = switch (body) {
			case PersonMetatype value -> value.getVersion();
			case PropertyVisibilityOverride value -> value.getVersion();
			case HistoryVisibility value -> value.getVersion();
			case io.oea.api.generated.model.PersonLinkMapping value -> value.getVersion();
			default -> throw new IllegalArgumentException("not a versioned resource: " + body);
		};
		return ResponseEntity.ok().eTag(IfMatch.etag(version)).body(body);
	}

	/** One property's visibility as the contract's {@code PropertyVisibilityEntry} (us-124 D2). */
	private static PropertyVisibilityEntry visibilityEntry(PropertyVisibility.Entry entry) {
		PropertyVisibility.Visibility visibility = entry.visibility();
		return new PropertyVisibilityEntry(PropertyVisibilityEntry.VisibilityModeEnum.fromValue(visibility.mode()),
				new LinkedHashSet<>(visibility.readRoles()), new LinkedHashSet<>(visibility.writeRoles()),
				entry.propertyDefId())
			.scopingConnectionType(visibility.scopingType())
			.propertyName(entry.name())
			.label(entry.name())
			.metatypes(entry.metatypes());
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
