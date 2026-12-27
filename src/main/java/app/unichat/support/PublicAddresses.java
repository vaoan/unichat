package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Which addresses an address a stranger named may reach: nothing on this machine or its local network (a link in a
 * message, a GIF's file). Pure.
 */
public final class PublicAddresses {
    private PublicAddresses() {}

    /** Nothing on this machine or its local network. */
    public static boolean isPublic(InetAddress a) {
        if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        return b.length == 4 ? isPublicV4(b) : isPublicV6(b);
    }

    private static boolean isPublicV4(byte[] b) {
        int first = b[0] & 0xFF;
        int second = b[1] & 0xFF;
        boolean sharedNat = first == 100 && (second & 0xC0) == 64; // 100.64.0.0/10
        boolean benchmarking = first == 198 && (second & 0xFE) == 18; // 198.18.0.0/15
        boolean protocolAssignments = first == 192 && second == 0 && b[2] == 0; // 192.0.0.0/24
        return first != 0 && first < 240 && !sharedNat && !benchmarking && !protocolAssignments; // 240.0.0.0/4 and broadcast
    }

    /** An IPv6 address that carries an IPv4 one is only as public as that one: NAT64 or 6to4 reach it all the same. */
    private static boolean isPublicV6(byte[] b) {
        if ((b[0] & 0xFE) == 0xFC) return false; // unique local, fc00::/7
        byte[] v4 = carriedV4(b);
        try {
            return v4 == null || isPublic(InetAddress.getByAddress(v4));
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static byte @Nullable [] carriedV4(byte[] b) {
        boolean sixToFour = (b[0] & 0xFF) == 0x20 && b[1] == 0x02; // 2002::/16, the IPv4 in bytes 2 to 5
        if (sixToFour) return java.util.Arrays.copyOfRange(b, 2, 6);
        byte[] nat64 = {0, 0x64, (byte) 0xFF, (byte) 0x9B, 0, 0, 0, 0, 0, 0, 0, 0}; // 64:ff9b::/96
        byte[] compatible = new byte[12]; // ::/96, the old "IPv4-compatible" form
        byte[] head = java.util.Arrays.copyOf(b, 12);
        return java.util.Arrays.equals(head, nat64) || java.util.Arrays.equals(head, compatible)
                ? java.util.Arrays.copyOfRange(b, 12, 16) : null;
    }
}
