package com.idigicloud.accountopening.ocr;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * HTTP client that communicates with the deployed Python OCR service.
 *
 * Python service base URL: https://idigi-ocr-service.onrender.com
 * Endpoint: POST /ocr/single
 * Content-Type: multipart/form-data
 * Fields:
 *   file      — binary document file
 *   doc_type  — aadhaar | pan | driving_license | ration_card
 *
 * Configured in application.properties:
 *   ocr.service.base-url=${OCR_SERVICE_URL:https://idigi-ocr-service.onrender.com}
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OcrServiceClient {

    @Value("${ocr.service.base-url}")
    private String ocrBaseUrl;

    private final RestTemplate restTemplate;

    // ─── Public API ────────────────────────────────────────────────────

    /**
     * Sends a document file to the Python OCR service for field extraction.
     *
     * @param request OCR request containing file bytes, file name, content-type, doc_type
     * @return OcrResponse with extracted fields; never null
     */
    public OcrResponse extractFields(OcrRequest request) {
        log.info("OCR: Starting extraction for docType={}, accountOpeningId={}, fileName={}",
                request.getDocType(), request.getAccountOpeningId(), request.getFileName());

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);

            // Build multipart body
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();

            // Part 1: file — wrap bytes in ByteArrayResource with filename
            ByteArrayResource fileResource = new ByteArrayResource(request.getFileBytes()) {
                @Override
                public String getFilename() {
                    return request.getFileName();
                }
            };
            HttpHeaders filePart = new HttpHeaders();
            filePart.setContentType(resolveMediaType(request.getContentType()));
            body.add("file", new HttpEntity<>(fileResource, filePart));

            // Part 2: doc_type
            body.add("doc_type", request.getDocType());

            HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

            ResponseEntity<OcrResponse> response = restTemplate.postForEntity(
                    ocrBaseUrl + "/ocr/single",
                    requestEntity,
                    OcrResponse.class
            );

            OcrResponse result = response.getBody();
            if (result == null) {
                log.warn("OCR: Null response from Python OCR service for accountOpeningId={}",
                        request.getAccountOpeningId());
                return buildFallbackResponse("OCR service returned empty response");
            }

            log.info("OCR: Extraction complete for accountOpeningId={} | success={}, confidence={}, "
                            + "name={}, hasMinFields={}",
                    request.getAccountOpeningId(),
                    result.isSuccess(),
                    result.getConfidence(),
                    result.getExtractedName(),
                    result.hasMinimumFields());

            return result;

        } catch (ResourceAccessException e) {
            log.warn("OCR: Service unreachable at {}. Returning fallback for accountOpeningId={}. Error: {}",
                    ocrBaseUrl, request.getAccountOpeningId(), e.getMessage());
            return buildFallbackResponse("OCR service unreachable — manual verification required");

        } catch (HttpClientErrorException e) {
            log.error("OCR: HTTP {} error for accountOpeningId={}: {}",
                    e.getStatusCode(), request.getAccountOpeningId(), e.getResponseBodyAsString());
            return buildFallbackResponse("OCR service error: " + e.getStatusCode());

        } catch (Exception e) {
            log.error("OCR: Unexpected error for accountOpeningId={}: {}",
                    request.getAccountOpeningId(), e.getMessage(), e);
            return buildFallbackResponse("OCR processing failed: " + e.getMessage());
        }
    }

    // ─── Private Helpers ───────────────────────────────────────────────

    /**
     * Builds a safe fallback OcrResponse when the Python service is unavailable.
     * This allows the account-opening workflow to continue with manually entered data.
     */
    private OcrResponse buildFallbackResponse(String reason) {
        return OcrResponse.builder()
                .success(false)
                .error(reason)
                .build();
    }

    /**
     * Resolves the Spring MediaType from a content-type string.
     * Defaults to application/octet-stream for unknown types.
     */
    private MediaType resolveMediaType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            return MediaType.parseMediaType(contentType);
        } catch (Exception e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    /**
     * Maps frontend/internal document type to Python OCR doc_type value.
     * Python accepts: aadhaar | pan | driving_license | ration_card
     *
     * @param documentType AADHAAR, PAN, DRIVING_LICENSE, RATION_CARD
     * @return lowercased Python-compatible doc_type
     */
    public static String toPythonDocType(String documentType) {
        if (documentType == null) return "aadhaar";
        return switch (documentType.toUpperCase().replace(" ", "_")) {
            case "AADHAAR"          -> "aadhaar";
            case "PAN"              -> "pan";
            case "DRIVING_LICENSE",
                 "DRIVING_LICENCE"  -> "driving_license";
            case "RATION_CARD"      -> "ration_card";
            default                 -> documentType.toLowerCase();
        };
    }
}
