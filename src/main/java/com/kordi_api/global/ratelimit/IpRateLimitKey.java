package com.kordi_api.global.ratelimit;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;

public final class IpRateLimitKey {

  private IpRateLimitKey() {}

  /** Count an IPv6 /64 together, and treat an IPv4-mapped address as IPv4. */
  public static String from(String ip) {
    if (ip == null || ip.isBlank()) {
      return "unknown";
    }
    if (ip.indexOf(':') < 0) {
      return ip;
    }
    try {
      // A literal containing ':' is parsed without a DNS lookup.
      InetAddress address = InetAddress.getByName(ip);
      if (address instanceof Inet6Address) {
        return HexFormat.of().formatHex(address.getAddress(), 0, 8) + "::/64";
      }
      return address.getHostAddress();
    } catch (UnknownHostException | SecurityException e) {
      return ip;
    }
  }
}
