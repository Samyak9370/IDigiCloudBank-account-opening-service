package com.idigicloud.accountopening.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * Application-level Spring bean configuration.
 *
 * CHANGES from original:
 *   - RestTemplate is now configured with connect and read timeouts.
 *     Python services on Render can cold-start (up to 30 seconds).
 *     Timeouts are configurable via application.properties.
 *
 * All original beans are preserved.
 */
@Configuration
public class AppConfig {

    /**
     * Connect timeout in milliseconds.
     * Default: 10000 (10 seconds) — handles Render cold starts.
     */
    @Value("${python.service.connect-timeout-ms:10000}")
    private int connectTimeoutMs;

    /**
     * Read timeout in milliseconds.
     * Default: 30000 (30 seconds) — OCR processing can take time.
     */
    @Value("${python.service.read-timeout-ms:30000}")
    private int readTimeoutMs;

    /**
     * RestTemplate configured with timeouts appropriate for Python services hosted on Render.
     * Render free-tier services cold-start in ~10–30 seconds.
     */
    @Bean
    public RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return new RestTemplate(factory);
    }
}
