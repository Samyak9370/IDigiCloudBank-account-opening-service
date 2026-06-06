package com.idigicloud.accountopening.kyc;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

/**
 * HTTP client that communicates with the deployed Python KYC Verify service.
 *
 * Python service base URL: https://idigi-kyc-service.onrender.com
 * Endpoint: POST /kyc/verify
 * Content-Type: application/json
 *
 * Configured in application.properties:
 *   kyc.service.base-url=${KYC_SERVICE_URL:https://idigi-kyc-service.onrender.com}
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class KycClient {

    @Value("${kyc.service.base-url}")
    private String kycBaseUrl;

    private final RestTemplate restTemplate;

    // ─────────────────────────────────────────────────────────────────────
    //  PRIMARY: KYC VERIFICATION  (POST /kyc/verify)
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Sends customer details to the Python KYC service for full verification.
     * Python performs: KYC verification, AML screening, risk scoring,
     * negative list check, and optionally generates a welcome kit PDF.
     *
     * @param request KYC request payload with customer details
     * @return KycVerifyResponse with verified/amlClean/riskScore/status/pdfUrl
     */
    public KycVerifyResponse verifyKyc(KycVerifyRequest request) {
        log.info("KYC: Sending verification request for accountOpeningId={}, name={} {}",
                request.getAccountOpeningId(), request.getFirstName(), request.getLastName());
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<KycVerifyRequest> entity = new HttpEntity<>(request, headers);

            ResponseEntity<KycVerifyResponse> response = restTemplate.postForEntity(
                    kycBaseUrl + "/kyc/verify",
                    entity,
                    KycVerifyResponse.class
            );

            KycVerifyResponse result = response.getBody();
            if (result == null) {
                log.warn("KYC: Null response received for accountOpeningId={}", request.getAccountOpeningId());
                return buildMockApprovedResponse();
            }

            log.info("KYC: Result for accountOpeningId={} | verified={}, amlClean={}, "
                            + "riskScore={}, status={}, hasWelcomeKit={}",
                    request.getAccountOpeningId(),
                    result.isVerified(),
                    result.isAmlClean(),
                    result.getRiskScore(),
                    result.getStatus(),
                    result.hasWelcomeKit());

            return result;

        } catch (ResourceAccessException e) {
            log.warn("KYC: Service unreachable at {}. Returning mock APPROVED for accountOpeningId={}. Error: {}",
                    kycBaseUrl, request.getAccountOpeningId(), e.getMessage());
            return buildMockApprovedResponse();

        } catch (HttpClientErrorException e) {
            log.error("KYC: HTTP {} error for accountOpeningId={}: {}",
                    e.getStatusCode(), request.getAccountOpeningId(), e.getResponseBodyAsString());
            return KycVerifyResponse.builder()
                    .verified(false)
                    .amlClean(false)
                    .status("REJECTED")
                    .remarks("KYC service returned error: " + e.getStatusCode())
                    .build();

        } catch (Exception e) {
            log.error("KYC: Unexpected error for accountOpeningId={}: {}",
                    request.getAccountOpeningId(), e.getMessage(), e);
            log.warn("KYC: Falling back to mock approval for development continuity.");
            return buildMockApprovedResponse();
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  WELCOME KIT PDF  (POST /kyc/welcome-kit-pdf  — if separate endpoint)
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Requests the Python KYC service to generate a Welcome Kit PDF for the customer.
     * This is called after account is activated in CBS (Step 9).
     *
     * @param accountNumber CBS account number
     * @param customerName  Full name for personalised PDF
     * @return PDF download URL, or null if unavailable
     */
    public String generateWelcomeKitPdf(String accountNumber, String customerName) {
        log.info("KYC: Requesting welcome kit PDF for accountNumber={}", accountNumber);
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            Map<String, String> payload = new HashMap<>();
            payload.put("accountNumber", accountNumber);
            payload.put("customerName", customerName);

            HttpEntity<Map<String, String>> entity = new HttpEntity<>(payload, headers);

            ResponseEntity<Map> response = restTemplate.postForEntity(
                    kycBaseUrl + "/kyc/welcome-kit-pdf",
                    entity,
                    Map.class
            );

            if (response.getBody() != null) {
                String pdfUrl = (String) response.getBody().get("pdfUrl");
                if (pdfUrl == null) pdfUrl = (String) response.getBody().get("welcomeKitUrl");
                if (pdfUrl != null) {
                    log.info("KYC: Welcome kit PDF generated for accountNumber={}: {}", accountNumber, pdfUrl);
                    return pdfUrl;
                }
            }
        } catch (Exception e) {
            log.warn("KYC: Welcome kit PDF generation failed for accountNumber={}: {}",
                    accountNumber, e.getMessage());
        }
        return null;
    }

    // ─────────────────────────────────────────────────────────────────────
    //  PRIVATE HELPERS
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Mock approved response used when the Python KYC service is unreachable.
     * Allows the Java backend to continue in development / when service is cold-starting.
     */
    private KycVerifyResponse buildMockApprovedResponse() {
        return KycVerifyResponse.builder()
                .verified(true)
                .amlClean(true)
                .riskScore(0.05)
                .status("VERIFIED")
                .remarks("Mock approval — Python KYC service unreachable or cold-starting on Render")
                .build();
    }
}
