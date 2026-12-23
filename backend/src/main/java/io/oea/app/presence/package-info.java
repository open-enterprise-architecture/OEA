/**
 * The presence of persons at an entity, catalog, dashboard or an entity in the state of a solution
 * (US-168, ADR-047): participants, their colours and the field somebody edits, in memory, and the sweep
 * that withdraws access. Nothing of it is persisted, logged with content or audited. The handshake is the
 * controller of the contract operations of the tag Presence.
 */
package io.oea.app.presence;
