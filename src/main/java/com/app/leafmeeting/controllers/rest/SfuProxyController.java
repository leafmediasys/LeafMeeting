package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.configs.SfuProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.util.Enumeration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/**
 * Transparent reverse proxy for SFU signaling endpoints.
 *
 * <p>Allows browsers to send all WebRTC signaling requests to the same-origin
 * Meet backend at {@code /api/v1/sfu/**}, which forwards them internally to the SFU
 * service at {@code sfu.service-url}.
 *
 * <p>This completely eliminates:
 * <ul>
 *   <li>Untrusted self-signed certificate rejections for cross-origin fetches on secondary ports.</li>
 *   <li>Mobile device connectivity failures where SFU node advertises {@code 127.0.0.1}.</li>
 *   <li>Cross-Origin Resource Sharing (CORS) preflight failures.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/sfu")
public class SfuProxyController {

    private static final Logger log = LoggerFactory.getLogger(SfuProxyController.class);

    private final RestClient restClient;
    private final String sfuBaseUrl;

    public SfuProxyController(
            SfuProperties sfuProperties,
            @Qualifier("sfuTrustAllRestClient") RestClient.Builder restClientBuilder) {
        this.sfuBaseUrl = sfuProperties.getServiceUrl().replaceAll("/+$", "");
        this.restClient = restClientBuilder.build();
    }

    @RequestMapping("/**")
    public ResponseEntity<byte[]> proxy(HttpServletRequest request, HttpMethod method) throws IOException {
        String servletPath = request.getRequestURI();
        // Normalize target path: support both /api/v1/sfu/rooms/... and /api/v1/sfu/api/v1/rooms/...
        String targetPath;
        if (servletPath.startsWith("/api/v1/sfu/api/v1/")) {
            targetPath = servletPath.substring("/api/v1/sfu".length());
        } else if (servletPath.startsWith("/api/v1/sfu/")) {
            targetPath = "/api/v1" + servletPath.substring("/api/v1/sfu".length());
        } else {
            targetPath = servletPath;
        }

        if (request.getQueryString() != null) {
            targetPath += "?" + request.getQueryString();
        }

        String targetUrl = sfuBaseUrl + targetPath;
        log.debug("SFU Proxy: {} {} -> {}", method, servletPath, targetUrl);
        byte[] body = StreamUtils.copyToByteArray(request.getInputStream());

        try {
            var requestSpec = restClient.method(method)
                    .uri(URI.create(targetUrl));

            if (body.length > 0) {
                requestSpec.body(body);
            }

            Enumeration<String> headerNames = request.getHeaderNames();
            while (headerNames.hasMoreElements()) {
                String headerName = headerNames.nextElement();
                if (!headerName.equalsIgnoreCase("host")
                        && !headerName.equalsIgnoreCase("content-length")) {
                    requestSpec.header(headerName, request.getHeader(headerName));
                }
            }

            return requestSpec.exchange((clientRequest, clientResponse) -> {
                byte[] responseBytes = StreamUtils.copyToByteArray(clientResponse.getBody());
                HttpHeaders responseHeaders = new HttpHeaders();
                clientResponse.getHeaders().forEach((name, values) -> {
                    if (!name.equalsIgnoreCase(HttpHeaders.TRANSFER_ENCODING)) {
                        responseHeaders.put(name, values);
                    }
                });
                return new ResponseEntity<>(responseBytes, responseHeaders, clientResponse.getStatusCode());
            });
        } catch (Exception ex) {
            log.warn("SFU proxy error for {} {}: {}", method, targetUrl, ex.getMessage());
            return ResponseEntity.status(502).body(("SFU proxy error: " + ex.getMessage()).getBytes());
        }
    }
}
