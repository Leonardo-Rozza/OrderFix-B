package com.leonardorozza.mvgrreparacionesbackend.config.filter;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;

/**
 * Resolves the client address for rate limiting. {@code X-Forwarded-For} is only consulted when
 * the socket peer belongs to a configured trusted proxy CIDR; the chain is then walked from the
 * right (closest hop) skipping trusted proxies, and the first untrusted entry is the client.
 * The walk stops at the first malformed token; a missing or unbounded header falls back to the socket peer.
 * A visitor named by our verified Cloudflare zone (see {@link EdgeFilter}) goes first.
 * Every returned address is canonicalized. No DNS lookups happen: literals are parsed strictly
 * by hand, never through {@code InetAddress.getByName}.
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
        byte[] visitor = request.getAttribute(EdgeFilter.VISITOR_ATTRIBUTE) instanceof String named ? parseLiteral(named) : null;
        if (visitor != null) return canonical(visitor);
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

    /**
     * What a limit counts: an IPv4 address, or the /64 network of an IPv6 one. A single home or server owns the whole
     * network, so counting each address would let it start again as many times as it wants.
     */
    public static String limitKey(String address) {
        byte[] bytes = parseLiteral(address);
        if (bytes == null || bytes.length == 4) return address;
        Arrays.fill(bytes, 8, 16, (byte) 0);
        return canonical(bytes) + "/64";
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

    /**
     * Strict numeric IPv4/IPv6 literal parser; returns null when invalid. It never calls
     * {@code InetAddress.getByName}, so attacker-controlled text can never reach a DNS lookup.
     * IPv4: exactly four decimal octets 0-255; leading zeros are rejected because stacks disagree
     * on whether {@code 010} is octal or decimal. IPv6: hex groups of 1-4 digits, at most one
     * {@code ::}, optional trailing dotted IPv4; zone ids ({@code %eth0}) are rejected. IPv4-mapped
     * IPv6 literals are returned as 4-byte IPv4 addresses.
     */
    static byte[] parseLiteral(String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_ADDRESS_LENGTH) return null;
        return text.indexOf(':') >= 0 ? parseIpv6(text) : parseIpv4(text);
    }

    private static byte[] parseIpv4(String text) {
        String[] octets = text.split("\\.", -1);
        if (octets.length != 4) return null;
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            String octet = octets[i];
            if (octet.isEmpty() || octet.length() > 3 || (octet.length() > 1 && octet.charAt(0) == '0')) return null;
            int value = 0;
            for (int j = 0; j < octet.length(); j++) {
                char c = octet.charAt(j);
                if (c < '0' || c > '9') return null;
                value = value * 10 + (c - '0');
            }
            if (value > 255) return null;
            out[i] = (byte) value;
        }
        return out;
    }

    private static byte[] parseIpv6(String text) {
        int compression = text.indexOf("::");
        if (compression >= 0 && text.indexOf("::", compression + 1) >= 0) return null;
        String head = compression >= 0 ? text.substring(0, compression) : text;
        String tail = compression >= 0 ? text.substring(compression + 2) : "";
        List<byte[]> headGroups = ipv6Groups(head, compression < 0);
        List<byte[]> tailGroups = compression >= 0 ? ipv6Groups(tail, true) : List.of();
        if (headGroups == null || tailGroups == null) return null;
        int groups = headGroups.size() + tailGroups.size();
        if (compression < 0 ? groups != 8 : groups > 7) return null;
        byte[] out = new byte[16];
        int pos = 0;
        for (byte[] group : headGroups) { out[pos++] = group[0]; out[pos++] = group[1]; }
        pos = 16 - 2 * tailGroups.size();
        for (byte[] group : tailGroups) { out[pos++] = group[0]; out[pos++] = group[1]; }
        boolean mapped = true;
        for (int i = 0; i < 10; i++) mapped &= out[i] == 0;
        if (mapped && out[10] == (byte) 0xff && out[11] == (byte) 0xff) {
            return new byte[] {out[12], out[13], out[14], out[15]};
        }
        return out;
    }

    /** Splits one side of an IPv6 literal into 16-bit groups; a dotted IPv4 tail is allowed only last and when {@code tailAllowed}. */
    private static List<byte[]> ipv6Groups(String part, boolean tailAllowed) {
        List<byte[]> groups = new ArrayList<>(8);
        if (part.isEmpty()) return groups;
        String[] tokens = part.split(":", -1);
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.indexOf('.') >= 0) {
                byte[] v4 = i == tokens.length - 1 && tailAllowed ? parseIpv4(token) : null;
                if (v4 == null) return null;
                groups.add(new byte[] {v4[0], v4[1]});
                groups.add(new byte[] {v4[2], v4[3]});
                continue;
            }
            if (token.isEmpty() || token.length() > 4) return null;
            int value = 0;
            for (int j = 0; j < token.length(); j++) {
                char c = token.charAt(j);
                int digit = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10
                        : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
                if (digit < 0) return null;
                value = value * 16 + digit;
            }
            groups.add(new byte[] {(byte) (value >> 8), (byte) value});
        }
        return groups;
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
