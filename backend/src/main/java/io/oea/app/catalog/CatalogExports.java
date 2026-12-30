package io.oea.app.catalog;

import io.oea.app.catalog.CatalogColumns.Resolved;
import io.oea.app.catalog.CatalogQueries.Channel;
import io.oea.app.metamodel.MetamodelLabels;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.app.shared.CsvFile;
import io.oea.app.shared.FileNames;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.catalog.CatalogQueryStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The export of a catalog as CSV (US-181, design D1 to D6 of us-181-catalog-csv-export): the result of the catalog
 * under the rules of the query, all rows in blocks of 1,000 from one state of the repository, at most 50,000 rows and
 * 50 MB, in the language of the request. The request is resolved by the code of the query, so that visibility and
 * filters are not implemented twice. At most four exports are built at the same time.
 */
@Service
public class CatalogExports {

	/** The most rows a file holds (owner decision 2026-12-30). */
	public static final int MAX_ROWS = 50_000;

	/** The most bytes a file holds before its last line: 50 MB. */
	public static final int MAX_BYTES = 50 * 1024 * 1024;

	/** The most exports built at the same time per backend instance. */
	public static final int MAX_CONCURRENT = 4;

	/** The time an export may take in total. */
	public static final Duration MAX_DURATION = Duration.ofSeconds(50);

	static final int BLOCK = 1000;

	private static final List<String> LOCALES = List.of("de", "en", "fr", "it");

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
		.withZone(ZoneOffset.UTC);

	private final CatalogQueries queries;

	private final CatalogQueryStore store;

	private final MetamodelLabels labels;

	private final AuditWriter audit;

	private final TransactionTemplate transactions;

	private final Clock clock;

	private final long timeoutMillis;

	private final int maxRows;

	private final int maxBytes;

	private final Duration maxDuration;

	private final Semaphore slots;

	@Autowired
	CatalogExports(CatalogQueries queries, CatalogQueryStore store, MetamodelLabels labels, AuditWriter audit,
			PlatformTransactionManager transactionManager, CatalogQueryProperties properties, Clock clock) {
		this(queries, store, labels, audit, transactionManager, properties, clock, MAX_ROWS, MAX_BYTES,
				MAX_DURATION, MAX_CONCURRENT);
	}

	/** The limits are injectable for tests; the constants above are the ones in operation. */
	CatalogExports(CatalogQueries queries, CatalogQueryStore store, MetamodelLabels labels, AuditWriter audit,
			PlatformTransactionManager transactionManager, CatalogQueryProperties properties, Clock clock,
			int maxRows, int maxBytes, Duration maxDuration, int concurrent) {
		this.queries = queries;
		this.store = store;
		this.labels = labels;
		this.audit = audit;
		this.transactions = new TransactionTemplate(transactionManager);
		this.transactions.setReadOnly(true);
		this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		this.clock = clock;
		this.timeoutMillis = properties.queryTimeout().toMillis();
		this.maxRows = maxRows;
		this.maxBytes = maxBytes;
		this.maxDuration = maxDuration;
		this.slots = new Semaphore(concurrent);
	}

	/** The file to hand out, with the number of rows written and whether the result was cut. */
	public record Export(String filename, byte[] body, int rows, boolean truncated) {
	}

	/** A time limit that was exceeded, inside the transaction of the read. */
	private static final class LimitExceeded extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final long limitMillis;

		LimitExceeded(long limitMillis) {
			super("Export above " + limitMillis + " ms", null, false, false);
			this.limitMillis = limitMillis;
		}

	}

	/** What the read gathered: the file and the override events still to be written. */
	private record Built(CatalogQueries.Resolution resolution, byte[] body, int rows, boolean truncated,
			List<Block> overrides) {
	}

	/** The values of one block read through an override role. */
	private record Block(int number, CatalogQueries.OverrideReads override) {
	}

	/**
	 * Exports the catalog. {@code request} holds sort, join modes, filters, filter mode, view and
	 * {@code includeDeleted}; its paging is not used.
	 *
	 * @throws CatalogExportBusyException while four exports are being built (429)
	 * @throws InvalidCatalogQueryException for invalid parameters or an unsupported {@code locale} (400)
	 * @throws CatalogQueryTimeoutException above a time limit (503)
	 */
	public Export export(OeaPrincipal principal, UUID catalogId, CatalogQueries.Request request, Channel channel,
			String locale) {
		if (!this.slots.tryAcquire()) {
			throw new CatalogExportBusyException();
		}
		try {
			return build(principal, catalogId, request, channel, (locale != null) ? locale : "en");
		}
		finally {
			this.slots.release();
		}
	}

	private Export build(OeaPrincipal principal, UUID catalogId, CatalogQueries.Request request, Channel channel,
			String locale) {
		boolean supported = LOCALES.contains(locale);
		// the labels are read before the transaction of the rows, which holds its connection
		Map<String, String> bundle = supported ? this.labels.bundle(locale).labels() : Map.of();
		Instant started = this.clock.instant();
		long[] exceedable = { this.timeoutMillis };
		Built built;
		try {
			built = this.transactions.execute((status) -> read(principal, catalogId, request, channel, locale,
					supported, new CatalogLabels(locale, bundle), started, exceedable));
		}
		catch (LimitExceeded ex) {
			throw timeout(principal, catalogId, channel, ex.limitMillis, null);
		}
		catch (DataAccessException ex) {
			if (!CatalogQueryStore.cancelled(ex)) {
				throw ex;
			}
			throw timeout(principal, catalogId, channel, exceedable[0], ex);
		}
		CatalogQueries.Resolution resolution = built.resolution();
		// the events of the values read through an override, each in its own transaction, before the file is sent
		for (Block block : built.overrides()) {
			this.queries.appendOverride(principal, catalogId, channel, block.number(), block.override());
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("channel", channel.tag());
		details.put("locale", locale);
		details.put("rows", built.rows());
		details.put("truncated", built.truncated());
		details.put("filters", (request.filters() != null) ? request.filters().size() : 0);
		details.put("includeDeleted", request.includeDeleted());
		if (request.view() != null) {
			details.put("view", request.view().toString());
		}
		this.audit.appendIndependently(new AuditEvent("catalog.exported", AuditEvent.Category.ACCESS,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"catalog", catalogId.toString(), details));
		String date = this.clock.instant().atOffset(ZoneOffset.UTC).toLocalDate().toString();
		return new Export(FileNames.slug(resolution.catalog().name(), "catalog") + "-" + date + ".csv", built.body(),
				built.rows(), built.truncated());
	}

	private CatalogQueryTimeoutException timeout(OeaPrincipal principal, UUID catalogId, Channel channel,
			long limitMillis, DataAccessException cause) {
		this.audit.appendIndependently(new AuditEvent("catalog.query-timeout", AuditEvent.Category.SECURITY,
				AuditEvent.Severity.WARNING, AuditEvent.Outcome.FAILURE, AuditEvent.Source.API,
				Sessions.actor(principal), "catalog", catalogId.toString(),
				Map.of("channel", channel.tag(), "limitMillis", limitMillis, "export", true)));
		return new CatalogQueryTimeoutException(cause);
	}

	/**
	 * Sets the statement limit of the next statement: the query limit, but not beyond the rest of the total.
	 * {@code exceedable} receives the limit a statement above it exceeds: the query limit or the total.
	 */
	private void limit(Instant started, long[] exceedable) {
		long elapsed = Duration.between(started, this.clock.instant()).toMillis();
		long remaining = this.maxDuration.toMillis() - elapsed;
		if (remaining < 1) {
			throw new LimitExceeded(this.maxDuration.toMillis());
		}
		exceedable[0] = (remaining < this.timeoutMillis) ? this.maxDuration.toMillis() : this.timeoutMillis;
		this.store.limitStatements(Math.min(this.timeoutMillis, remaining));
	}

	private Built read(OeaPrincipal principal, UUID catalogId, CatalogQueries.Request request, Channel channel,
			String locale, boolean supported, CatalogLabels texts, Instant started, long[] exceedable) {
		limit(started, exceedable);
		List<String> invalid = new ArrayList<>();
		if (!supported) {
			invalid.add("locale");
		}
		CatalogQueries.Resolution resolution = this.queries.resolve(principal, catalogId, request, invalid);
		List<Resolved> columns = resolution.columns();
		List<CatalogQueries.QueryJoin> joins = resolution.joins().stream().map(CatalogQueries.ResolvedJoin::result).toList();
		CsvFile file = new CsvFile();
		file.append(header(columns, joins, request.includeDeleted(), texts));
		List<CatalogQueryStore.QueryColumn> queryColumns = resolution.queryColumns();
		UUID primary = resolution.catalog().primaryMetatypeId();
		List<Block> overrides = new ArrayList<>();
		List<Object> after = null;
		int written = 0;
		int number = 0;
		boolean truncated = false;
		boolean more = true;
		while (more && written < this.maxRows) {
			limit(started, exceedable);
			int size = Math.min(BLOCK, this.maxRows - written);
			List<CatalogQueryStore.Row> block = this.store.page(primary, queryColumns, resolution.storeRowsJoins(),
					resolution.filter(), resolution.storeSort(), 0, size, after);
			List<CatalogQueries.Row> rows = this.queries.rows(resolution, block);
			int fitting = 0;
			for (CatalogQueries.Row row : rows) {
				if (!file.append(cells(row, columns, resolution.joins(), request.includeDeleted(), texts),
						this.maxBytes)) {
					truncated = true;
					break;
				}
				fitting++;
			}
			written += fitting;
			CatalogQueries.OverrideReads found = this.queries.findOverride(resolution.access(), columns,
					resolution.joins(), rows.subList(0, fitting));
			if (found != null) {
				overrides.add(new Block(number, found));
			}
			number++;
			if (truncated) {
				break;
			}
			more = block.size() == size;
			after = block.isEmpty() ? null : block.get(block.size() - 1).keys();
		}
		if (!truncated && more && written >= this.maxRows) {
			// one more row decides whether the result is cut
			limit(started, exceedable);
			truncated = !this.store
				.page(primary, queryColumns, resolution.storeRowsJoins(), resolution.filter(), resolution.storeSort(),
						0, 1, after)
				.isEmpty();
		}
		if (truncated) {
			file.append(List.of(texts.truncated(written)));
		}
		return new Built(resolution, file.toBytes(), written, truncated, overrides);
	}

	private static List<Object> header(List<Resolved> columns, List<CatalogQueries.QueryJoin> joins,
			boolean includeDeleted, CatalogLabels texts) {
		List<Object> header = new ArrayList<>();
		for (Resolved column : columns) {
			header.add(texts.header(column.result()));
		}
		for (CatalogQueries.QueryJoin join : joins) {
			for (CatalogQueries.Column column : join.columns()) {
				header.add(join.name() + ": " + texts.header(column));
			}
		}
		if (includeDeleted) {
			header.add(texts.deleted());
		}
		return header;
	}

	private static List<Object> cells(CatalogQueries.Row row, List<Resolved> columns,
			List<CatalogQueries.ResolvedJoin> joins, boolean includeDeleted, CatalogLabels texts) {
		List<Object> cells = new ArrayList<>();
		for (Resolved column : columns) {
			cells.add(cell(column.result(), texts.value(column.result(), row.values().get(column.result().key()))));
		}
		for (CatalogQueries.ResolvedJoin join : joins) {
			List<CatalogQueries.JoinResult> results = row.joinResults().getOrDefault(join.join().id(), List.of());
			for (CatalogQueries.Column column : join.result().columns()) {
				if (join.rows()) {
					cells.add(cell(column,
							results.isEmpty() ? null : texts.value(column, results.get(0).values().get(column.key()))));
				}
				else {
					List<String> values = results.stream()
						.map((result) -> texts.value(column, result.values().get(column.key())))
						.map((value) -> (value != null) ? value : "")
						.toList();
					cells.add(values.stream().allMatch(String::isEmpty) ? "" : String.join("; ", values));
				}
			}
		}
		if (includeDeleted) {
			cells.add(row.deletedAt() != null ? TIME.format(row.deletedAt()) : "");
		}
		return cells;
	}

	/** A value of a column of type number stays a number; everything else is a text. */
	private static Object cell(CatalogQueries.Column column, String value) {
		if (value == null) {
			return "";
		}
		return "number".equals(column.filterType()) ? new CsvFile.Numeric(value) : value;
	}

}
