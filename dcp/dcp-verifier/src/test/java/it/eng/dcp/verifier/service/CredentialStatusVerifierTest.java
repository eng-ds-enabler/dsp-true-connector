package it.eng.dcp.verifier.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import it.eng.dcp.common.client.SimpleOkHttpRestClient;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CredentialStatusVerifierTest {

    private static final String ISSUER_DID = "did:web:issuer.example";
    private static final String STATUS_URL = "https://issuer.example/status/1";
    private static final int MIN_LIST_BYTES = 16 * 1024;
    private static final int MAX_CACHE_ENTRIES = 256;
    private static final BiConsumer<SignedJWT, String> ACCEPT_PROOF = (jwt, issuer) -> { };

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-17T12:00:00Z"));

    @Mock
    private SimpleOkHttpRestClient httpClient;

    private ECKey issuerKey;
    private CredentialStatusVerifier statusVerifier;

    @BeforeEach
    void setUp() throws JOSEException {
        issuerKey = new ECKeyGenerator(Curve.P_256).keyID(ISSUER_DID + "#key-1").generate();
        statusVerifier = new CredentialStatusVerifier(httpClient, objectMapper, clock);
    }

    @Test
    @DisplayName("Reject an empty credentialStatus array without fetching a list")
    void shouldRejectEmptyStatusArray() throws IOException {
        assertThrows(SecurityException.class, () -> checkStatus(objectMapper.createArrayNode()));
        verify(httpClient, never()).executeCallWithoutRedirects(any(Request.class));
    }

    @Test
    @DisplayName("Check every entry of a credentialStatus array")
    void shouldCheckEveryEntryOfStatusArray() throws Exception {
        stubList(statusList(false, new byte[] {0x40}, STATUS_URL));
        JsonNode statuses = objectMapper.valueToTree(List.of(entry(false, "0"), entry(false, "1")));

        SecurityException exception = assertThrows(SecurityException.class, () -> checkStatus(statuses));

        assertEquals("Credential revoked", exception.getMessage());
        verify(httpClient, times(1)).executeCallWithoutRedirects(any(Request.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"suspension", "message", ""})
    @DisplayName("Reject a status purpose other than revocation without fetching a list")
    void shouldRejectUnsupportedPurpose(String purpose) throws IOException {
        Map<String, Object> entry = Map.of("type", "StatusList2021Entry", "statusPurpose", purpose,
                "statusListCredential", STATUS_URL, "statusListIndex", "0");

        assertThrows(SecurityException.class, () -> checkStatus(objectMapper.valueToTree(entry)));
        verify(httpClient, never()).executeCallWithoutRedirects(any(Request.class));
    }

    @Test
    @DisplayName("Reject an unsupported status entry type")
    void shouldRejectUnsupportedEntryType() {
        Map<String, Object> entry = Map.of("type", "RevocationList2020Status", "statusPurpose", "revocation",
                "statusListCredential", STATUS_URL, "statusListIndex", "0");

        SecurityException exception = assertThrows(SecurityException.class,
                () -> checkStatus(objectMapper.valueToTree(entry)));

        assertEquals("Unsupported credential status type", exception.getMessage());
    }

    @Test
    @DisplayName("Fail closed when the status list endpoint answers with an error status")
    void shouldRejectNonSuccessResponse() throws Exception {
        when(httpClient.executeCallWithoutRedirects(any(Request.class)))
                .thenAnswer(invocation -> response(invocation.getArgument(0), 404, "not found"));

        assertThrows(SecurityException.class, () -> checkStatus(entry(false, "0")));
    }

    @Test
    @DisplayName("Fail closed when the status list endpoint is unreachable")
    void shouldRejectUnreachableEndpoint() throws Exception {
        when(httpClient.executeCallWithoutRedirects(any(Request.class)))
                .thenThrow(new IOException("connection refused"));

        SecurityException exception = assertThrows(SecurityException.class, () -> checkStatus(entry(false, "0")));

        assertEquals("Unable to fetch or verify status list", exception.getMessage());
    }

    @Test
    @DisplayName("Reject a redirected status list response")
    void shouldRejectRedirectedResponse() throws Exception {
        String list = statusList(false, new byte[] {0}, STATUS_URL);
        when(httpClient.executeCallWithoutRedirects(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            Response redirect = new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(302).message("Found").build();
            return response(request, 200, list).newBuilder().priorResponse(redirect).build();
        });

        SecurityException exception = assertThrows(SecurityException.class, () -> checkStatus(entry(false, "0")));

        assertEquals("Status list request failed", exception.getMessage());
    }

    @Test
    @DisplayName("Reject an HTTP status list when server TLS is enabled")
    void shouldRejectHttpStatusListWhenServerTlsEnabled() {
        SecurityException exception = assertThrows(SecurityException.class,
                () -> statusVerifier.verify(entry(false, "0", "http://issuer.example.com/status"),
                        ISSUER_DID, true, true, ACCEPT_PROOF));

        assertEquals("Invalid or insecure status list endpoint", exception.getMessage());
    }

    @Test
    @DisplayName("Reject a status list response larger than the size limit")
    void shouldRejectOversizedResponse() throws Exception {
        String oversized = "a".repeat(1024 * 1024 + 1);
        when(httpClient.executeCallWithoutRedirects(any(Request.class)))
                .thenAnswer(invocation -> response(invocation.getArgument(0), 200, oversized));

        SecurityException exception = assertThrows(SecurityException.class, () -> checkStatus(entry(false, "0")));

        assertEquals("Status list response too large", exception.getMessage());
    }

    @Test
    @DisplayName("Reject a status list whose proof does not verify")
    void shouldRejectWhenProofVerificationFails() throws Exception {
        stubList(statusList(false, new byte[] {0}, STATUS_URL));
        BiConsumer<SignedJWT, String> rejectProof = (jwt, issuer) -> {
            throw new SecurityException("Invalid status list signature");
        };

        SecurityException exception = assertThrows(SecurityException.class,
                () -> statusVerifier.verify(entry(false, "0"), ISSUER_DID, false, false, rejectProof));

        assertEquals("Invalid status list signature", exception.getMessage());
    }

    @Test
    @DisplayName("Reject an encodedList that is not gzip-compressed")
    void shouldRejectInvalidCompression() throws Exception {
        String notGzip = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[MIN_LIST_BYTES]);
        stubList(statusListWithEncodedList(false, notGzip));

        SecurityException exception = assertThrows(SecurityException.class, () -> checkStatus(entry(false, "0")));

        assertEquals("Unable to fetch or verify status list", exception.getMessage());
    }

    @Test
    @DisplayName("Reject a VC 2.0 encodedList without the multibase base64url prefix")
    void shouldRejectBitstringWithoutMultibasePrefix() throws Exception {
        stubList(statusListWithEncodedList(true, gzipBase64(new byte[MIN_LIST_BYTES])));

        SecurityException exception = assertThrows(SecurityException.class, () -> checkStatus(entry(true, "0")));

        assertEquals("Invalid bitstring encoding", exception.getMessage());
    }

    @Test
    @DisplayName("Reject an index beyond the end of the decoded list")
    void shouldRejectIndexBeyondList() throws Exception {
        stubList(statusList(false, new byte[] {0}, STATUS_URL));

        SecurityException exception = assertThrows(SecurityException.class,
                () -> checkStatus(entry(false, String.valueOf(MIN_LIST_BYTES * 8))));

        assertEquals("Status list index outside list", exception.getMessage());
    }

    @Test
    @DisplayName("Do not reuse a cached list after its own expiry, even within the cache TTL")
    void shouldExpireCacheAtListExpiry() throws Exception {
        String shortLived = createJwt(new JWTClaimsSet.Builder(
                SignedJWT.parse(statusList(false, new byte[] {0}, STATUS_URL)).getJWTClaimsSet())
                .expirationTime(Date.from(clock.instant().plusSeconds(60))).build());
        String revoked = statusList(false, new byte[] {(byte) 0x80}, STATUS_URL);
        when(httpClient.executeCallWithoutRedirects(any(Request.class)))
                .thenAnswer(invocation -> response(invocation.getArgument(0), 200, shortLived))
                .thenAnswer(invocation -> response(invocation.getArgument(0), 200, revoked));

        assertDoesNotThrow(() -> checkStatus(entry(false, "0")));
        clock.advance(Duration.ofSeconds(61));

        assertThrows(SecurityException.class, () -> checkStatus(entry(false, "0")));
        verify(httpClient, times(2)).executeCallWithoutRedirects(any(Request.class));
    }

    @Test
    @DisplayName("Evict the least recently used list once the cache is full")
    void shouldBoundCacheSize() throws Exception {
        when(httpClient.executeCallWithoutRedirects(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return response(request, 200, statusList(false, new byte[] {0}, request.url().toString()));
        });

        for (int i = 0; i <= MAX_CACHE_ENTRIES; i++) {
            checkStatus(entry(false, "0", STATUS_URL + "/" + i));
        }
        checkStatus(entry(false, "0", STATUS_URL + "/" + MAX_CACHE_ENTRIES));
        verify(httpClient, times(MAX_CACHE_ENTRIES + 1)).executeCallWithoutRedirects(any(Request.class));

        checkStatus(entry(false, "0", STATUS_URL + "/0"));
        verify(httpClient, times(MAX_CACHE_ENTRIES + 2)).executeCallWithoutRedirects(any(Request.class));
    }

    private void checkStatus(JsonNode status) {
        statusVerifier.verify(status, ISSUER_DID, false, false, ACCEPT_PROOF);
    }

    private JsonNode entry(boolean vc20, String index) {
        return entry(vc20, index, STATUS_URL);
    }

    private JsonNode entry(boolean vc20, String index, String url) {
        return objectMapper.valueToTree(Map.of(
                "type", vc20 ? "BitstringStatusListEntry" : "StatusList2021Entry",
                "statusPurpose", "revocation",
                "statusListCredential", url,
                "statusListIndex", index));
    }

    private void stubList(String jwt) throws IOException {
        when(httpClient.executeCallWithoutRedirects(any(Request.class)))
                .thenAnswer(invocation -> response(invocation.getArgument(0), 200, jwt));
    }

    private Response response(Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("status")
                .body(ResponseBody.create(body, MediaType.parse("application/jwt"))).build();
    }

    private String statusList(boolean vc20, byte[] bits, String url) throws Exception {
        String encoded = gzipBase64(Arrays.copyOf(bits, MIN_LIST_BYTES));
        return statusList(vc20, vc20 ? "u" + encoded : encoded, url);
    }

    private String statusListWithEncodedList(boolean vc20, String encodedList) throws JOSEException {
        return statusList(vc20, encodedList, STATUS_URL);
    }

    private String statusList(boolean vc20, String encodedList, String url) throws JOSEException {
        Map<String, Object> subject = Map.of(
                "id", url + "#list",
                "type", vc20 ? "BitstringStatusList" : "StatusList2021",
                "statusPurpose", "revocation",
                "encodedList", encodedList);
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer(ISSUER_DID).jwtID(url);
        if (vc20) {
            claims.claim("id", url)
                    .claim("issuer", ISSUER_DID)
                    .claim("type", List.of("VerifiableCredential", "BitstringStatusListCredential"))
                    .claim("credentialSubject", subject);
        } else {
            claims.claim("vc", Map.of("id", url, "issuer", ISSUER_DID,
                    "type", List.of("VerifiableCredential", "StatusList2021Credential"),
                    "credentialSubject", subject));
        }
        return createJwt(claims.build());
    }

    private String createJwt(JWTClaimsSet claims) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(issuerKey.getKeyID()).build(),
                claims);
        jwt.sign(new ECDSASigner(issuerKey));
        return jwt.serialize();
    }

    private static String gzipBase64(byte[] bits) throws IOException {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(bits);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(compressed.toByteArray());
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
