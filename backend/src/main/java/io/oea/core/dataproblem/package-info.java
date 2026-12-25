/**
 * Persistence of the data problems of the message log (ADR-051: SQL only in core): the entities and the
 * proposals of solutions that lack a value of a mandatory or recommended property, and the entity sets of the
 * filters (design D3 of us-172-message-log). A read store over several tables, as the stores of the catalog
 * query and the lineage.
 */
package io.oea.core.dataproblem;
