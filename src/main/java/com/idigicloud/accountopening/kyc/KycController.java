package com.idigicloud.accountopening.kyc;

import com.idigicloud.accountopening.dto.response.ApiResponse;
import com.idigicloud.accountopening.entity.AccountOpeningRequest;
import com.idigicloud.accountopening.entity.User;
import com.idigicloud.accountopening.enums.AccountOpeningStatus;
import com.idigicloud.accountopening.exception.InvalidOperationException;
import com.idigicloud.accountopening.ocr.OcrKycOrchestrationService;
import com.idigicloud.accountopening.repository.AccountOpeningRequestRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * KYC Controller — interfaces with the Python KYC Verify service.
 *
 * CHANGES from original:
 *   - POST /api/kyc/verify now builds a full KycVerifyRequest with all required fields
 *     (accountOpeningId, firstName, lastName, dateOfBirth, income, depositAmount,
 *      mobile, email, pincode, occupation) as expected by the Python service.
 *   - POST /api/kyc/ocr removed (OCR is now triggered via /document/upload automatically)
 *   - GET  /api/kyc/status/{id} is UNCHANGED
 */
@RestController
@RequestMapping("/kyc")
@RequiredArgsConstructor
@Slf4j
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "KYC Verification", description = "Interfaces with Python KYC service for identity and AML verification")
public class KycController {

    private final KycClient kycClient;
    private final AccountOpeningRequestRepository requestRepository;
    private final OcrKycOrchestrationService ocrKycOrchestrationService;

    // ─────────────────────────────────────────────────────────────────────
    //  POST /api/kyc/verify  — Manual KYC trigger (Step 5)
    // ─────────────────────────────────────────────────────────────────────
    @PostMapping("/verify")
    @Operation(
        summary     = "Step 5 — KYC Verification",
        description = "Sends customer details to the Python KYC service for verification, "
                    + "AML screening, negative list check, and risk scoring. "
                    + "Updates account opening status accordingly. "
                    + "NOTE: When using document upload flow, KYC is triggered automatically. "
                    + "This endpoint is for manual / re-verification scenarios."
    )
    public ResponseEntity<ApiResponse<KycResultResponse>> verifyKyc(
            @Valid @RequestBody KycVerifyRequestBody body) {

        AccountOpeningRequest opening = requestRepository.findById(body.getAccountOpeningRequestId())
                .orElseThrow(() -> new InvalidOperationException(
                        "Account opening request not found: " + body.getAccountOpeningRequestId()));

        User user = opening.getUser();

        // Build the full KycVerifyRequest with ALL fields the Python service expects
        KycVerifyRequest kycRequest = KycVerifyRequest.builder()
                .accountOpeningId("ACC-" + body.getAccountOpeningRequestId())
                .firstName(user != null ? user.getFirstName() : body.getFirstName())
                .lastName(user != null ? user.getLastName() : body.getLastName())
                .dateOfBirth(body.getDateOfBirth())
                .mobile(user != null ? user.getMobileNumber() : body.getMobile())
                .email(user != null ? user.getEmail() : body.getEmail())
                .pincode(body.getPincode() != null ? body.getPincode() : "000000")
                .occupation(body.getOccupation() != null ? body.getOccupation() : "salaried")
                .income(body.getIncome() != null ? body.getIncome() : 500000L)
                .depositAmount(
                        opening.getInitialFundingAmount() != null
                        ? opening.getInitialFundingAmount().longValue()
                        : (body.getDepositAmount() != null ? body.getDepositAmount() : 0L)
                )
                .build();

        log.info("KYC: Manual verification request for accountOpeningId={}, name={} {}",
                kycRequest.getAccountOpeningId(), kycRequest.getFirstName(), kycRequest.getLastName());

        KycVerifyResponse kycResponse = kycClient.verifyKyc(kycRequest);

        // Update status
        if (kycResponse.isApproved()) {
            opening.setStatus(AccountOpeningStatus.KYC_VERIFIED);
            log.info("KYC: APPROVED for accountOpeningId={}", opening.getId());
        } else {
            opening.setStatus(AccountOpeningStatus.KYC_PENDING);
            log.warn("KYC: FAILED/PENDING for accountOpeningId={}, status={}, remarks={}",
                    opening.getId(), kycResponse.getStatus(), kycResponse.getRemarks());
        }

        // Store welcome kit URL if Python returned one
        if (kycResponse.hasWelcomeKit()) {
            opening.setWelcomeKitReference(kycResponse.resolveWelcomeKitUrl());
        }
        requestRepository.save(opening);

        KycResultResponse result = KycResultResponse.builder()
                .accountOpeningRequestId(opening.getId())
                .verified(kycResponse.isVerified())
                .amlClean(kycResponse.isAmlClean())
                .riskScore(kycResponse.getRiskScore())
                .kycStatus(kycResponse.getStatus())
                .remarks(kycResponse.getRemarks())
                .welcomeKitUrl(kycResponse.resolveWelcomeKitUrl())
                .accountOpeningStatus(opening.getStatus().name())
                .approved(kycResponse.isApproved())
                .build();

        String message = kycResponse.isApproved()
                ? "KYC verification passed — account opening can proceed"
                : "KYC verification failed or requires manual review";

        return ResponseEntity.ok(ApiResponse.success(message, result));
    }

    // ─────────────────────────────────────────────────────────────────────
    //  GET /api/kyc/status/{accountOpeningRequestId}  (UNCHANGED)
    // ─────────────────────────────────────────────────────────────────────
    @GetMapping("/status/{accountOpeningRequestId}")
    @Operation(summary = "Get KYC status for an account opening request")
    public ResponseEntity<ApiResponse<KycStatusResponse>> getKycStatus(
            @PathVariable Long accountOpeningRequestId) {

        AccountOpeningRequest opening = requestRepository.findById(accountOpeningRequestId)
                .orElseThrow(() -> new InvalidOperationException(
                        "Account opening request not found: " + accountOpeningRequestId));

        boolean kycDone = opening.getStatus() == AccountOpeningStatus.KYC_VERIFIED
                || opening.getStatus() == AccountOpeningStatus.ACTIVE;

        KycStatusResponse status = KycStatusResponse.builder()
                .accountOpeningRequestId(accountOpeningRequestId)
                .currentStatus(opening.getStatus().name())
                .kycVerified(kycDone)
                .canProceed(kycDone)
                .welcomeKitUrl(opening.getWelcomeKitReference())
                .build();

        return ResponseEntity.ok(ApiResponse.success("KYC status fetched", status));
    }

    // ─── Inner DTOs ───────────────────────────────────────────────────────

    @Data
    public static class KycVerifyRequestBody {
        @NotNull  private Long    accountOpeningRequestId;
        private String firstName;
        private String lastName;
        private String dateOfBirth;   // YYYY-MM-DD
        private String mobile;
        private String email;
        private String pincode;
        private String occupation;    // salaried | self_employed | business | retired
        private Long   income;
        private Long   depositAmount;
    }

    @Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class KycResultResponse {
        private Long    accountOpeningRequestId;
        private boolean verified;
        private boolean amlClean;
        private Double  riskScore;
        private String  kycStatus;
        private String  remarks;
        private String  welcomeKitUrl;
        private String  accountOpeningStatus;
        private boolean approved;
    }

    @Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class KycStatusResponse {
        private Long    accountOpeningRequestId;
        private String  currentStatus;
        private boolean kycVerified;
        private boolean canProceed;
        private String  welcomeKitUrl;
    }
}
