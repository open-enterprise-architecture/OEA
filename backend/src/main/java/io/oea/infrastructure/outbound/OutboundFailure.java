package io.oea.infrastructure.outbound;

/** An outbound request that was refused or failed; the reason is one the API reports. */
public class OutboundFailure extends RuntimeException {

	/** Why an outbound request failed; the code is the value of the contract's enum. */
	public enum Reason {

		ADDRESS_NOT_ALLOWED("address-not-allowed"), UNREACHABLE("unreachable"), TIMEOUT("timeout"),
		INVALID_RESPONSE("invalid-response"), NOT_HTTPS("not-https");

		private final String code;

		Reason(String code) {
			this.code = code;
		}

		public String code() {
			return this.code;
		}

	}

	private final Reason reason;

	public OutboundFailure(Reason reason, Throwable cause) {
		super(reason.code(), cause);
		this.reason = reason;
	}

	public OutboundFailure(Reason reason) {
		this(reason, null);
	}

	public Reason reason() {
		return this.reason;
	}

}
