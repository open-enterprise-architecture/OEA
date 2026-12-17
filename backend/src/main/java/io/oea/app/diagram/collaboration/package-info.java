/**
 * The real-time collaboration session of a diagram (US-161, ADR-047): participants, their colours,
 * pointers and selections in memory, and the sweep that withdraws access. Nothing of it is persisted or
 * audited. The handshake is the controller of the contract operation {@code getDiagramCollaboration}.
 */
package io.oea.app.diagram.collaboration;
