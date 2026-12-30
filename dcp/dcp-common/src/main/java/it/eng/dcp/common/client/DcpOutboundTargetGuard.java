package it.eng.dcp.common.client;

import it.eng.dcp.common.util.DcpTransportSecurity;
import okhttp3.Dns;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Restricts outbound DCP requests to permitted schemes and public network targets.
 */
public final class DcpOutboundTargetGuard implements Dns, Interceptor {

    private final boolean allowInsecureHttp;
    private final boolean sslEnabled;
    private final Set<String> allowedInternalHosts;
    private final Dns delegate;

    /**
     * Creates a guard for DCP URLs and DNS results.
     *
     * @param allowInsecureHttp whether development HTTP is allowed
     * @param sslEnabled whether TLS is enabled on the local server
     * @param allowedInternalHosts exact hostnames or IP literals permitted to resolve internally
     * @param delegate DNS implementation used to resolve hostnames
     */
    public DcpOutboundTargetGuard(boolean allowInsecureHttp, boolean sslEnabled,
            Set<String> allowedInternalHosts, Dns delegate) {
        this.allowInsecureHttp = allowInsecureHttp;
        this.sslEnabled = sslEnabled;
        this.allowedInternalHosts = allowedInternalHosts.stream()
                .filter(host -> !host.isBlank())
                .map(DcpOutboundTargetGuard::normalizeHost)
                .collect(Collectors.toUnmodifiableSet());
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Resolves a hostname and rejects prohibited addresses unless the hostname is explicitly allow-listed.
     *
     * @param hostname the host to resolve
     * @return the resolved addresses
     * @throws UnknownHostException if resolution fails or returns a prohibited address
     */
    @Override
    public List<InetAddress> lookup(String hostname) throws UnknownHostException {
        List<InetAddress> addresses = delegate.lookup(hostname);
        if (!allowedInternalHosts.contains(normalizeHost(hostname))
                && addresses.stream().anyMatch(DcpOutboundTargetGuard::isProhibitedAddress)) {
            throw new UnknownHostException("DCP target resolves to a prohibited address: " + hostname);
        }
        return addresses;
    }

    /**
     * Validates the request scheme for every outbound exchange, including followed redirects.
     *
     * @param chain the outbound network interceptor chain
     * @return the network response
     * @throws IOException if the request cannot be executed
     */
    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        rejectProhibitedIpLiteral(request.url().host());
        DcpTransportSecurity.requireSecure(request.url().toString(), "DCP outbound target",
                allowInsecureHttp, sslEnabled);
        return chain.proceed(request);
    }

    private void rejectProhibitedIpLiteral(String hostname) throws UnknownHostException {
        if (!allowedInternalHosts.contains(normalizeHost(hostname)) && isIpLiteralHost(hostname)
                && isProhibitedAddress(InetAddress.getByName(hostname))) {
            throw new UnknownHostException("DCP target is a prohibited IP address: " + hostname);
        }
    }

    private static boolean isIpLiteralHost(String hostname) {
        return !hostname.isEmpty() && (hostname.indexOf(':') >= 0
                || hostname.chars().allMatch(character -> Character.isDigit(character) || character == '.'));
    }

    private static boolean isProhibitedAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        return address instanceof Inet6Address && isUniqueLocalIpv6(address.getAddress());
    }

    private static boolean isUniqueLocalIpv6(byte[] address) {
        return (address[0] & 0xFE) == 0xFC;
    }

    private static String normalizeHost(String hostname) {
        String normalized = hostname.toLowerCase(Locale.ROOT);
        return normalized.endsWith(".") ? normalized.substring(0, normalized.length() - 1) : normalized;
    }
}
