package com.accsaber.backend.util;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.regex.Pattern;

public final class PublicAddresses {

    private static final Pattern IPV4_LITERAL = Pattern.compile("[0-9.]+");

    private PublicAddresses() {
    }

    public static boolean isLiteral(String host) {
        return host == null || host.isEmpty() || host.indexOf(':') >= 0 || host.startsWith("[")
                || IPV4_LITERAL.matcher(host).matches();
    }

    public static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        return address instanceof Inet4Address ? isPublicV4(b) : isPublicV6(b);
    }

    private static boolean isPublicV4(byte[] b) {
        int first = b[0] & 0xFF;
        int second = b[1] & 0xFF;
        boolean carrierGradeNat = first == 100 && (second & 0xC0) == 64;
        boolean benchmarking = first == 198 && (second & 0xFE) == 18;
        boolean protocolAssignments = first == 192 && second == 0 && b[2] == 0;
        return first != 0 && first < 240 && !carrierGradeNat && !benchmarking && !protocolAssignments;
    }

    private static boolean isPublicV6(byte[] b) {
        boolean uniqueLocal = (b[0] & 0xFE) == 0xFC;
        boolean nat64 = b[0] == 0 && b[1] == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B;
        boolean sixToFour = b[0] == 0x20 && b[1] == 0x02;
        return !uniqueLocal && !nat64 && !sixToFour;
    }
}
