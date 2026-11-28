package app.unichat.server;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Whether this computer reaches the internet: opens a connection (and sends nothing) to sites the bridges use anyway. */
final class Internet {
    private static final List<String> HOSTS = List.of("discord.com", "web.whatsapp.com", "telegram.org");
    private static final int TIMEOUT_MS = 3_000;

    private Internet() {}

    /**
     * This computer's own addresses, loopback aside: they change when it moves to another network (the phone's hotspot
     * to the Wi-Fi), which leaves every open connection on the old one. IPv4 only: macOS gives itself a new temporary
     * IPv6 address now and then on the same network; link-local ones (169.254…, no DHCP answer yet) say nothing of
     * where it is. So a move on IPv6 alone, or to a network that hands out the same address, goes unnoticed: the
     * other rounds (stuck for 10 min, the internet back) still catch it. Empty when they can't be read.
     */
    static Set<String> addresses() {
        Set<String> out = new TreeSet<>();
        try {
            var all = NetworkInterface.getNetworkInterfaces();
            if (all == null) return Set.of();
            for (NetworkInterface n : Collections.list(all)) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (says(a)) out.add(a.getHostAddress());
                }
            }
        } catch (IOException e) {
            return Set.of();
        }
        return out;
    }

    /** Whether {@code a} says which network this computer is on: IPv4, neither loopback nor link-local. */
    static boolean says(InetAddress a) {
        return a instanceof java.net.Inet4Address && !a.isLinkLocalAddress() && !a.isLoopbackAddress();
    }

    @SuppressFBWarnings(value = "UNENCRYPTED_SOCKET", justification = "only connects to port 443 of a known site to see whether the internet is there, and closes; nothing is sent")
    static boolean reachable() {
        for (String host : HOSTS) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, 443), TIMEOUT_MS);
                return true;
            } catch (IOException e) {
                // Try the next one: a single site being down isn't the internet being down.
            }
        }
        return false;
    }
}
