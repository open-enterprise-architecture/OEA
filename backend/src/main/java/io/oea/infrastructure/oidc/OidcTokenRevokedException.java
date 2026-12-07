package io.oea.infrastructure.oidc;

/** The userinfo endpoint answered 401: the provider no longer accepts the access token (US-001 AC4). */
public class OidcTokenRevokedException extends RuntimeException {

	public OidcTokenRevokedException(String message) {
		super(message);
	}

}
