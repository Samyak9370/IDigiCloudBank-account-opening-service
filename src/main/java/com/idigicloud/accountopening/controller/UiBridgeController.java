package com.idigicloud.accountopening.controller;

import com.idigicloud.accountopening.cbs.CbsClient;
import com.idigicloud.accountopening.dto.response.ApiResponse;
import com.idigicloud.accountopening.exception.ResourceNotFoundException;
import com.idigicloud.accountopening.ocr.OcrKycOrchestrationService;
import com.idigicloud.accountopening.ocr.OcrKycResult;
import com.idigicloud.accountopening.ocr.OcrResponse;
import com.idigicloud.accountopening.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * Bridge controller that maps the exact API paths the Next.js frontend uses
 * (as defined in src/services/accountApi.ts) to the real backend services.
 *
 * CHANGES from original:
 *   - POST /document/upload now accepts MultipartFile and triggers OCR + KYC pipeline
 *   - POST /document/ocr-preview runs OCR-only for field preview
 *   - All other endpoints remain UNCHANGED (frontend compatibility preserved)
 */
@RestController
@RequiredArgsConstructor
@Slf4j
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "UI Bridge APIs", description = "Exact endpoint paths matching the Next.js frontend (accountApi.ts)")
public class UiBridgeController {

    private final CbsClient cbsClient;
    private final UserRepository userRepository;
    private final OcrKycOrchestrationService ocrKycOrchestrationService;

    // ─────────────────────────────────────────────────────────
    //  GET /customer/search  (UNCHANGED)
    // ─────────────────────────────────────────────────────────
    @GetMapping("/customer/search")
    @Operation(
        summary     = "Search customer (UI endpoint)",
        description = "Matches frontend accountApi.ts: GET /customer/search?customerType=&searchBy=&searchValue=. "
                    + "Delegates to CBS mock for customer lookup."
    )
    public ResponseEntity<ApiResponse<JsonNode>> searchCustomer(
            @RequestParam(required = false) String customerType,
            @RequestParam(required = false) String searchBy,
            @RequestParam(required = false) String searchValue,
            @AuthenticationPrincipal UserDetails userDetails) {

        log.info("UI /customer/search => customerType={}, searchBy={}, searchValue={}",
                customerType, searchBy, searchValue);

        if (searchValue == null || searchValue.isBlank()) {
            return ResponseEntity.ok(ApiResponse.success("Please provide a search value", null));
        }
        String cbsSearchBy = mapSearchBy(searchBy);
        try {
            JsonNode cbsResult = cbsClient.searchCustomer(cbsSearchBy, searchValue);
            return ResponseEntity.ok(ApiResponse.success("Customer found", cbsResult));
        } catch (Exception e) {
            log.warn("CBS customer search failed: {}", e.getMessage());
            return ResponseEntity.ok(ApiResponse.failure("No customer found with " + searchBy + ": " + searchValue));
        }
    }

    // ─────────────────────────────────────────────────────────
    //  GET /products  (UNCHANGED)
    // ─────────────────────────────────────────────────────────
    @GetMapping("/products")
    @Operation(
        summary     = "Get available products (UI endpoint)",
        description = "Matches frontend accountApi.ts: GET /products."
    )
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getProducts() {
        log.info("UI /products => returning product catalog");
        List<Map<String, Object>> products = List.of(
            Map.of("productCode", "CPSAVIUTAOO1", "productName", "Regular Savings Account",
                   "accountType", "Savings", "productClass", "CASA", "productGroup", "PGSAVIUTAOO1",
                   "offerCode", "OFFERSAVIUTAOO1", "offerName", "SAVINGS OFFER",
                   "currency", "INR", "totalFees", 5),
            Map.of("productCode", "CPCURUTAOO1", "productName", "Business Current Account",
                   "accountType", "Current", "productClass", "CASA", "productGroup", "PGCURUTAOO1",
                   "offerCode", "OFFERCURUTAOO1", "offerName", "CURRENT OFFER",
                   "currency", "INR", "totalFees", 10),
            Map.of("productCode", "CPTDUTAOO1", "productName", "Term Deposit",
                   "accountType", "TD", "productClass", "TD", "productGroup", "PGTDUTAOO1",
                   "offerCode", "OFFERTDUTAOO1", "offerName", "TERM DEPOSIT OFFER",
                   "currency", "INR", "totalFees", 0),
            Map.of("productCode", "CPRDUTAOO1", "productName", "Recurring Deposit",
                   "accountType", "RD", "productClass", "RD", "productGroup", "PGRDUTAOO1",
                   "offerCode", "OFFERRDUTAOO1", "offerName", "RD OFFER",
                   "currency", "INR", "totalFees", 0)
        );
        return ResponseEntity.ok(ApiResponse.success("Products fetched", products));
    }

    // ─────────────────────────────────────────────────────────
    //  POST /account/create  (UNCHANGED)
    // ─────────────────────────────────────────────────────────
    @PostMapping("/account/create")
    @Operation(
        summary     = "Create account — full payload (UI endpoint)",
        description = "Matches frontend accountApi.ts: POST /account/create."
    )
    public ResponseEntity<ApiResponse<JsonNode>> createAccount(
            @RequestBody Map<String, Object> accountData,
            @AuthenticationPrincipal UserDetails userDetails) {

        log.info("UI /account/create => customerId={}", accountData.get("customerId"));
        String customerId = getStr(accountData, "customerId");
        String branchCode = getStr(accountData, "branchCode");
        String accountType = getStr(accountData, "accountType");
        String modeOfOp   = getStr(accountData, "modeOfOperation");

        if (customerId == null || customerId.isBlank()) {
            return ResponseEntity.ok(ApiResponse.failure("customerId is required"));
        }
        try {
            Map<String, Object> cbsPayload = Map.of(
                    "customerId",      customerId,
                    "accountType",     accountType != null ? accountType : "CASA",
                    "branchCode",      branchCode != null ? branchCode : "UTIBOO134",
                    "bankCode",        "AXB",
                    "currencyCode",    "INR",
                    "modeOfOperation", modeOfOp != null ? modeOfOp : "SINGLE"
            );
            JsonNode cbsResponse = cbsClient.openAccount(cbsPayload);
            return ResponseEntity.ok(ApiResponse.success("Account created successfully", cbsResponse));
        } catch (Exception e) {
            log.error("Account creation failed: {}", e.getMessage());
            return ResponseEntity.ok(ApiResponse.failure("Account creation failed: " + e.getMessage()));
        }
    }

    // ─────────────────────────────────────────────────────────
    //  POST /document/upload  ← UPDATED: Now triggers OCR + KYC
    //  Frontend: uploadDocument(formData)  multipart/form-data
    // ─────────────────────────────────────────────────────────
    @PostMapping(value = "/document/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
        summary     = "Upload KYC document with OCR + KYC verification (UI endpoint)",
        description = "Matches frontend accountApi.ts: POST /document/upload (multipart). "
                    + "Receives the KYC document file, runs Python OCR extraction, "
                    + "then triggers Python KYC verification automatically. "
                    + "Returns extracted OCR fields + KYC verification result."
    )
    public ResponseEntity<ApiResponse<OcrKycResult>> uploadDocument(
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(required = false) String documentType,
            @RequestParam(required = false) String documentCategory,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) Long accountOpeningId) {

        log.info("UI /document/upload => documentType={}, accountOpeningId={}, fileName={}",
                documentType, accountOpeningId,
                file != null ? file.getOriginalFilename() : "none");

        // ── Validate required fields ──────────────────────────────────────
        if (file == null || file.isEmpty()) {
            log.warn("UI /document/upload => No file received");
            // Graceful: return a stub response so frontend doesn't break
            OcrKycResult stub = OcrKycResult.builder()
                    .accountOpeningId(accountOpeningId)
                    .documentId("DOC-" + System.currentTimeMillis())
                    .ocrSuccess(false)
                    .kycStatus("PENDING")
                    .kycRemarks("No file uploaded — OCR skipped")
                    .accountOpeningStatus("DOCUMENTS_UPLOADED")
                    .build();
            return ResponseEntity.ok(ApiResponse.success("Document recorded (no file provided)", stub));
        }

        if (accountOpeningId == null) {
            return ResponseEntity.ok(ApiResponse.failure("accountOpeningId is required"));
        }

        try {
            // ── Run full OCR + KYC pipeline ───────────────────────────────
            String docType     = documentType     != null ? documentType     : "AADHAAR";
            String docCategory = documentCategory != null ? documentCategory : "ID_PROOF";

            OcrKycResult result = ocrKycOrchestrationService.processDocumentUploadWithOcrAndKyc(
                    file, docType, docCategory, accountOpeningId);

            String message = result.isKycApproved()
                    ? "Document processed successfully — KYC verified"
                    : "Document uploaded — KYC pending review";

            log.info("UI /document/upload complete => accountOpeningId={}, kycApproved={}, status={}",
                    accountOpeningId, result.isKycApproved(), result.getAccountOpeningStatus());

            return ResponseEntity.ok(ApiResponse.success(message, result));

        } catch (ResourceNotFoundException e) {
            log.error("UI /document/upload => Account opening not found: {}", e.getMessage());
            return ResponseEntity.ok(ApiResponse.failure(e.getMessage()));
        } catch (Exception e) {
            log.error("UI /document/upload => Unexpected error for accountOpeningId={}: {}",
                    accountOpeningId, e.getMessage(), e);
            return ResponseEntity.ok(ApiResponse.failure("Document upload failed: " + e.getMessage()));
        }
    }

    // ─────────────────────────────────────────────────────────
    //  POST /document/ocr-preview  ← NEW: OCR-only for field preview
    //  Frontend can call this to show extracted fields before submission
    // ─────────────────────────────────────────────────────────
    @PostMapping(value = "/document/ocr-preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
        summary     = "Preview OCR extraction (no KYC)",
        description = "Runs Python OCR on the uploaded document and returns extracted fields "
                    + "for user preview. Does NOT trigger KYC verification."
    )
    public ResponseEntity<ApiResponse<OcrResponse>> previewOcr(
            @RequestPart("file") MultipartFile file,
            @RequestParam String documentType,
            @RequestParam Long accountOpeningId) {

        log.info("UI /document/ocr-preview => documentType={}, accountOpeningId={}",
                documentType, accountOpeningId);
        try {
            OcrResponse ocrResult = ocrKycOrchestrationService.runOcrOnly(
                    file, documentType, accountOpeningId);
            return ResponseEntity.ok(ApiResponse.success("OCR extraction completed", ocrResult));
        } catch (Exception e) {
            log.error("OCR preview failed for accountOpeningId={}: {}", accountOpeningId, e.getMessage());
            return ResponseEntity.ok(ApiResponse.failure("OCR preview failed: " + e.getMessage()));
        }
    }

    // ─────────────────────────────────────────────────────────
    //  POST /nominee  (UNCHANGED)
    // ─────────────────────────────────────────────────────────
    @PostMapping("/nominee")
    @Operation(
        summary     = "Add nominee (UI endpoint)",
        description = "Matches frontend accountApi.ts: POST /nominee."
    )
    public ResponseEntity<ApiResponse<JsonNode>> addNominee(
            @RequestBody Map<String, Object> nomineeData) {

        log.info("UI /nominee => accountNumber={}", nomineeData.get("accountNumber"));
        try {
            JsonNode cbsResponse = cbsClient.addNominee(nomineeData);
            return ResponseEntity.ok(ApiResponse.success("Nominee added successfully", cbsResponse));
        } catch (Exception e) {
            log.error("Add nominee failed: {}", e.getMessage());
            return ResponseEntity.ok(ApiResponse.failure("Failed to add nominee: " + e.getMessage()));
        }
    }

    // ─── Private Helpers ──────────────────────────────────────────────────

    private String getStr(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val != null ? val.toString() : null;
    }

    private String mapSearchBy(String frontendSearchBy) {
        if (frontendSearchBy == null) return "CUSTOMER_ID";
        return switch (frontendSearchBy.toLowerCase().replace(" ", "_")) {
            case "customer_id"   -> "CUSTOMER_ID";
            case "mobile_number",
                 "mobile"        -> "MOBILE_NUMBER";
            case "email"         -> "EMAIL";
            case "aadhaar"       -> "AADHAAR";
            case "pan"           -> "PAN";
            default              -> "CUSTOMER_ID";
        };
    }
}
