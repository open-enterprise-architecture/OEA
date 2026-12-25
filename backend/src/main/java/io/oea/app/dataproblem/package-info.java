/**
 * The data problems of the message log (US-172, REQ-222; design D1 to D3 of us-172-message-log): the list of
 * missing values and open issues, shared by all open logs per state of the repository, and its filters. The
 * package depends on {@code app.entity}, {@code app.metamodel} and {@code app.catalog}; none of them depends on it,
 * so that no package cycle arises (ADR-051).
 */
package io.oea.app.dataproblem;
