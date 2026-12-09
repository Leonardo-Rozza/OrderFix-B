package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 * Resolves the client address for rate limiting. {@code X-Forwarded-For} is only consulted when
 * the socket peer belongs to a configured trusted proxy CIDR; the chain is then walked from the
 * right (closest hop) skipping trusted proxies, and the first untrusted entry is the client.
 * The walk stops at the first malformed token; a missing or unbounded header falls back to the socket peer. Every returned address is canonicalized. No DNS lookups happen:
 * only numeric IP literals are accepted.
 */
public final class TrustedProxyClientAddressResolver {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final int MAX_TRUSTED_CIDRS = 64;
    private static final int MAX_FORWARDED_LENGTH = 1024;
    private static final int MAX_FORWARDED_HOPS = 16;
    private static final int MAX_ADDRESS_LENGTH = 64;

    private final List<Cidr> trustedProxies;

    /** An empty list trusts no proxy: the socket peer is always used. Invalid entries fail fast. */
    public TrustedProxyClientAddressResolver(List<String> trustedProxyCidrs) {
        if (trustedProxyCidrs == null || trustedProxyCidrs.size() > MAX_TRUSTED_CIDRS) {
            throw invalidConfiguration();
        }
        List<Cidr> parsed = new ArrayList<>(trustedProxyCidrs.size());
        for (String cidr : trustedProxyCidrs) {
            parsed.add(parseCidr(cidr));
        }
        this.trustedProxies = List.copyOf(parsed);
    }

    public String resolve(HttpServletRequest request) {
        byte[] peerBytes = parseLiteral(request.getRemoteAddr());
        String peer = peerBytes != null ? canonical(peerBytes) : bounded(request.getRemoteAddr());
        if (trustedProxies.isEmpty() || peerBytes == null || !isTrusted(peerBytes)) {
            return peer;
        }
        String[] hops = forwardedHops(request);
        if (hops == null) {
            return peer;
        }
        for (int i = hops.length - 1; i >= 0; i--) {
            byte[] hop = parseLiteral(hops[i].trim());
            if (hop == null) {
                break; // a malformed token cannot be attributed: never look past it
            }
            if (!isTrusted(hop)) {
                return canonical(hop);
            }
        }
        return peer;
    }

    /** One textual form per address so the same client always maps to the same bucket. */
    private static String canonical(byte[] address) {
        try {
            return InetAddress.getByAddress(address).getHostAddress();
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e); // unreachable: length is 4 or 16
        }
    }

    private boolean isTrusted(byte[] address) {
        for (Cidr proxy : trustedProxies) {
            if (proxy.contains(address)) return true;
        }
        return false;
    }

    private static String[] forwardedHops(HttpServletRequest request) {
        Enumeration<String> headers = request.getHeaders(FORWARDED_FOR);
        if (headers == null || !headers.hasMoreElements()) return null;
        StringBuilder joined = new StringBuilder();
        while (headers.hasMoreElements()) {
            String value = headers.nextElement();
            if (value == null) return null;
            if (joined.length() > 0) joined.append(',');
            joined.append(value);
            if (joined.length() > MAX_FORWARDED_LENGTH) return null;
        }
        String[] tokens = joined.toString().split(",", -1);
        return tokens.length > MAX_FORWARDED_HOPS ? null : tokens;
    }

    /** Parses a numeric IPv4/IPv6 literal without ever touching DNS; returns null when invalid. */
    private static byte[] parseLiteral(String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_ADDRESS_LENGTH) return null;
        boolean v6 = text.indexOf(':') >= 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || c == '.' || (v6 && (c == ':'
                    || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')));
            if (!ok) return null;
        }
        if (!v6 && !text.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return null;
        try {
            // IPv4-mapped IPv6 literals come back as 4-byte IPv4 addresses.
            return InetAddress.getByName(text).getAddress();
        } catch (UnknownHostException | RuntimeException e) {
            return null;
        }
    }

    private static Cidr parseCidr(String raw) {
        if (raw == null) throw invalidConfiguration();
        String cidr = raw.trim();
        int slash = cidr.indexOf('/');
        if (slash <= 0 || slash != cidr.lastIndexOf('/') || slash == cidr.length() - 1) {
            throw invalidConfiguration();
        }
        byte[] network = parseLiteral(cidr.substring(0, slash));
        if (network == null) throw invalidConfiguration();
        String prefixText = cidr.substring(slash + 1);
        if (prefixText.length() > 3 || !prefixText.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw invalidConfiguration();
        }
        int prefix = Integer.parseInt(prefixText);
        if (cidr.substring(0, slash).indexOf(':') >= 0 && network.length == 4) {
            // ::ffff:a.b.c.d/N shares the IPv4 trust domain (N counts from the 128-bit address).
            if (prefix < 96 || prefix > 128) throw invalidConfiguration();
            prefix -= 96;
        } else if (prefix > network.length * 8) {
            throw invalidConfiguration();
        }
        return new Cidr(network, prefix);
    }

    private static String bounded(String value) {
        if (value == null || value.isBlank()) return "unknown";
        return value.length() <= MAX_ADDRESS_LENGTH ? value : value.substring(0, MAX_ADDRESS_LENGTH);
    }

    private static IllegalArgumentException invalidConfiguration() {
        return new IllegalArgumentException("Configuración inválida de security.rate-limit.trusted-proxy-cidrs");
    }

    private record Cidr(byte[] network, int prefix) {
        boolean contains(byte[] address) {
            if (address.length != network.length) return false;
            for (int bit = 0; bit < prefix; bit++) {
                int mask = 1 << (7 - bit % 8);
                if ((address[bit / 8] & mask) != (network[bit / 8] & mask)) return false;
            }
            return true;
        }
    }
}
