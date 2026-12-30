package it.eng.dcp.common.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eng.dcp.common.exception.DcpResponseTooLargeException;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * Minimal implementation of HTTP client functionality for DID resolution and generic HTTP operations.
 * This class provides HTTP request execution with optional JSON deserialization,
 * matching the OkHttpRestClient interface from tools without requiring the full dependency.
 */
@Slf4j
public class SimpleOkHttpRestClient {

    private final OkHttpClient okHttpClient;
    private final ObjectMapper objectMapper;

    /**
     * Constructor with OkHttpClient only.
     * Uses a default ObjectMapper for JSON operations.
     *
     * @param okHttpClient The OkHttpClient to use
     */
    public SimpleOkHttpRestClient(OkHttpClient okHttpClient) {
        this(okHttpClient, new ObjectMapper());
    }

    /**
     * Constructor with OkHttpClient and custom ObjectMapper.
     *
     * @param okHttpClient The OkHttpClient to use
     * @param objectMapper The ObjectMapper to use for JSON serialization/deserialization
     */
    public SimpleOkHttpRestClient(OkHttpClient okHttpClient, ObjectMapper objectMapper) {
        this.okHttpClient = okHttpClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Executes an HTTP request.
     * This matches the signature of OkHttpRestClient.executeCall() used by HttpDidResolverService.
     *
     * @param request The request to execute
     * @return The response, or null if an error occurs
     */
    public Response executeCall(Request request) {
        try {
            return okHttpClient.newCall(request).execute();
        } catch (IOException e) {
            log.error("Error while executing HTTP call to {}: {}", request.url(), e.getMessage(), e);
            return null;
        }
    }

    /**
     * Executes a request without following redirects.
     *
     * @param request the request to execute
     * @return the response, which the caller must close
     * @throws IOException if the request fails
     */
    public Response executeCallWithoutRedirects(Request request) throws IOException {
        return okHttpClient.newBuilder().followRedirects(false).followSslRedirects(false)
                .build().newCall(request).execute();
    }

    /**
     * Executes an HTTP request with custom headers and deserializes the response body to the specified type.
     * This method builds a request with the provided URL, HTTP method, headers, and optional request body,
     * then executes it and deserializes a successful response to the target class.
     *
     * @param <T>          The type of the expected response object
     * @param url          The target URL for the request
     * @param method       The HTTP method (GET, POST, etc.)
     * @param headers      A map of HTTP headers to include in the request (can be null or empty)
     * @param requestBody  The request body (can be null for GET requests)
     * @param responseType The class type to deserialize the response into
     * @return The deserialized response object, or null if the response has no body
     * @throws IOException if an I/O error occurs during request execution or response deserialization
     */
    public <T> T executeAndDeserialize(String url, String method, Map<String, String> headers,
                                       RequestBody requestBody, Class<T> responseType) throws IOException {
        return executeAndDeserializeInternal(url, method, headers, requestBody, responseType, 0);
    }

    /**
     * Executes an HTTP request and rejects a response that exceeds the supplied size limit.
     *
     * @param <T> the type of the expected response object
     * @param url the target URL for the request
     * @param method the HTTP method
     * @param headers headers to include in the request
     * @param requestBody the optional request body
     * @param responseType the class to deserialize the response into
     * @param maxResponseBytes the maximum permitted response size in bytes
     * @return the deserialized response object, or null if the response has no body
     * @throws IllegalArgumentException if the response limit is not between 1 and Integer.MAX_VALUE - 1
     * @throws DcpResponseTooLargeException if the response exceeds the configured limit
     * @throws IOException if an I/O error occurs during request execution or response deserialization
     */
    public <T> T executeAndDeserialize(String url, String method, Map<String, String> headers,
            RequestBody requestBody, Class<T> responseType, int maxResponseBytes) throws IOException {
        if (maxResponseBytes <= 0 || maxResponseBytes == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("maxResponseBytes must be between 1 and Integer.MAX_VALUE - 1");
        }
        return executeAndDeserializeInternal(url, method, headers, requestBody, responseType, maxResponseBytes);
    }

    private <T> T executeAndDeserializeInternal(String url, String method, Map<String, String> headers,
            RequestBody requestBody, Class<T> responseType, int maxResponseBytes) throws IOException {
        // Build the request
        Request.Builder requestBuilder = new Request.Builder().url(url);

        // Add headers if provided
        if (headers != null && !headers.isEmpty()) {
            headers.forEach(requestBuilder::addHeader);
        }

        // Set the HTTP method
        requestBuilder.method(method, requestBody);

        Request request = requestBuilder.build();
        log.debug("Executing {} request to {}", method, url);

        // Execute the request
        try (Response response = okHttpClient.newCall(request).execute()) {
            int statusCode = response.code();
            log.debug("Response status code: {}", statusCode);
            ResponseBody body = response.body();
            if (body == null) {
                if (!response.isSuccessful()) {
                    throw new IOException("HTTP request failed with status " + statusCode);
                }
                log.warn("Response body is null for request to {}", url);
                return null;
            }

            byte[] responseBody = readBody(body, url, maxResponseBytes);
            if (!response.isSuccessful()) {
                log.error("Request to {} failed with status {}", url, statusCode);
                throw new IOException("HTTP request failed with status " + statusCode);
            }
            return objectMapper.readValue(responseBody, responseType);
        } catch (IOException e) {
            log.error("Error while executing HTTP call to {}: {}", url, e.getMessage(), e);
            throw e;
        }
    }

    private static byte[] readBody(ResponseBody body, String url, int maxResponseBytes) throws IOException {
        try (InputStream stream = body.byteStream()) {
            if (maxResponseBytes == 0) {
                return stream.readAllBytes();
            }
            byte[] bytes = stream.readNBytes(maxResponseBytes + 1);
            if (bytes.length > maxResponseBytes) {
                throw new DcpResponseTooLargeException(url, maxResponseBytes);
            }
            return bytes;
        }
    }
}
