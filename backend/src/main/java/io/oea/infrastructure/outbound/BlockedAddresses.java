package io.oea.infrastructure.outbound;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * The addresses an outbound request may not reach unless its host is allowed (REQ-178 AC1, design D3):
 * loopback, link-local, site-local and private, unique-local, any-local, multicast, CGNAT and the cloud
 * metadata addresses, also as IPv4-mapped IPv6 addresses.
 */
public final class BlockedAddresses {

	private BlockedAddresses() {
	}

	public static boolean isBlocked(InetAddress address) {
		byte[] bytes = address.getAddress();
		if (address instanceof Inet6Address && isIpv4Mapped(bytes)) {
			bytes = new byte[] { bytes[12], bytes[13], bytes[14], bytes[15] };
			return blockedV4(bytes);
		}
		if (address instanceof Inet4Address) {
			return blockedV4(bytes);
		}
		return address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
				|| address.isAnyLocalAddress() || address.isMulticastAddress() || (bytes[0] & 0xfe) == 0xfc
				// fd00:ec2::254, the metadata address of AWS, lies in fc00::/7 already
				|| address.getHostAddress().equals("fd00:ec2:0:0:0:0:0:254");
	}

	private static boolean blockedV4(byte[] b) {
		int first = b[0] & 0xff;
		int second = b[1] & 0xff;
		return first == 0 || first == 10 || first == 127 || (first == 169 && second == 254)
				|| (first == 172 && second >= 16 && second <= 31) || (first == 192 && second == 168)
				|| (first == 100 && second >= 64 && second <= 127) || first >= 224;
	}

	private static boolean isIpv4Mapped(byte[] bytes) {
		for (int i = 0; i < 10; i++) {
			if (bytes[i] != 0) {
				return false;
			}
		}
		return bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff;
	}

}
