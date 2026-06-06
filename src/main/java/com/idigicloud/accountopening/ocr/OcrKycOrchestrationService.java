package com.idigicloud.accountopening.ocr;

import com.idigicloud.accountopening.entity.AccountDocument;
import com.idigicloud.accountopening.entity.AccountOpeningRequest;
import com.idigicloud.accountopening.entity.User;
import com.idigicloud.accountopening.enums.AccountOpeningStatus;
import com.idigicloud.accountopening.exception.InvalidOperationException;
import com.idigicloud.accountopening.exception.ResourceNotFoundException;
import com.idigicloud.accountopening.kyc.KycClient;
import com.idigicloud.accountopening.kyc.KycVerifyRequest;
import com.idigicloud.accountopening.kyc.KycVerifyResponse;
import com.idigicloud.accountopening.repository.AccountDocumentRepository;
import com.idigicloud.accountopening.repository.AccountOpeningRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;

/**
 * Orchestration service that implements the full OCR → KYC pipeline:
 *
 * Step 1: Receive uploaded KYC document (MultipartFile)
 * Step 2: Call Python OCR service  (OcrServiceClient)
 * Step 3: Parse & map OCR response fields
 * Step 4: Build KYC verification payload from OCR output + user profile
 * Step 5: Call Python KYC Verify service  (KycClient)
 * Step 6: Process KYC result
 * Step 7: Update AccountOpeningRequest status
 * Step 8: Save OCR-verified document record
 * Step 9: Return combined result
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OcrKycOrchestrationService {

    private final OcrServiceClient ocrServiceClient;
    private final KycClient kycClient;
    private final AccountOpeningRequestRepository requestRepository;
    private final AccountDocumentRepository documentRepository;

    // ─────────────────────────────────────────────────────────────────────
    //  PRIMARY: Full OCR + KYC pipeline triggered by document upload
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Full pipeline: OCR document extraction → KYC verification.
     *
     * Called from UiBridgeController.uploadDocument() after receiving a multipart file.
     *
     * @param file               uploaded KYC document (MultipartFile)
     * @param documentType       AADHAAR | PAN | DRIVING_LICENSE | RATION_CARD
     * @param documentCategory   ID_PROOF | ADDRESS_PROOF
     * @param accountOpeningId   AccountOpeningRequest ID
     * @return OcrKycResult containing OCR fields + KYC result
     */
    @Transactional
    public OcrKycResult processDocumentUploadWithOcrAndKyc(
            MultipartFile file,
            String documentType,
            String documentCategory,
            Long accountOpeningId) throws IOException {

        log.info("OcrKyc: Starting full pipeline for accountOpeningId={}, documentType={}",
                accountOpeningId, documentType);

        // ── 1. Fetch the account opening request ──────────────────────────
        AccountOpeningRequest opening = requestRepository.findById(accountOpeningId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Account opening request not found: " + accountOpeningId));

        // ── 2. Persist the document record first ──────────────────────────
        String documentId = "DOC-" + System.currentTimeMillis();
        AccountDocument document = AccountDocument.builder()
                .documentType(documentType)
                .documentCategory(documentCategory)
                .fileName(file.getOriginalFilename())
                .filePath("/uploads/" + documentId + "_" + file.getOriginalFilename())
                .documentId(documentId)
                .versionNo(1)
                .indexCategory("CUSTOMER")
                .isVerified(false)
                .accountOpeningRequest(opening)
                .build();
        documentRepository.save(document);
        log.info("OcrKyc: Document saved with id={} for accountOpeningId={}", documentId, accountOpeningId);

        // ── 3. Build OCR request ───────────────────────────────────────────
        OcrRequest ocrRequest = OcrRequest.builder()
                .fileBytes(file.getBytes())
                .fileName(file.getOriginalFilename() != null ? file.getOriginalFilename() : documentType + ".jpg")
                .contentType(file.getContentType())
                .docType(OcrServiceClient.toPythonDocType(documentType))
                .accountOpeningId(String.valueOf(accountOpeningId))
                .build();

        // ── 4. Call Python OCR service ─────────────────────────────────────
        OcrResponse ocrResponse = ocrServiceClient.extractFields(ocrRequest);
        log.info("OcrKyc: OCR completed for accountOpeningId={} | success={}, name={}, confidence={}",
                accountOpeningId, ocrResponse.isSuccess(),
                ocrResponse.getExtractedName(), ocrResponse.getConfidence());

        // ── 5. Mark document as OCR-verified if extraction succeeded ──────
        if (ocrResponse.isSuccess() && ocrResponse.hasMinimumFields()) {
            document.setVerified(true);
            documentRepository.save(document);
        }

        // ── 6. Build KYC verification payload ─────────────────────────────
        KycVerifyRequest kycRequest = buildKycRequest(opening, ocrResponse, accountOpeningId);

        // ── 7. Call Python KYC Verify service ─────────────────────────────
        KycVerifyResponse kycResponse = kycClient.verifyKyc(kycRequest);
        log.info("OcrKyc: KYC completed for accountOpeningId={} | approved={}, status={}, riskScore={}",
                accountOpeningId, kycResponse.isApproved(),
                kycResponse.getStatus(), kycResponse.getRiskScore());

        // ── 8. Update account opening status ──────────────────────────────
        if (kycResponse.isApproved()) {
            opening.setStatus(AccountOpeningStatus.KYC_VERIFIED);
            log.info("OcrKyc: KYC APPROVED → status=KYC_VERIFIED for accountOpeningId={}", accountOpeningId);
        } else {
            opening.setStatus(AccountOpeningStatus.KYC_PENDING);
            log.warn("OcrKyc: KYC PENDING/FAILED for accountOpeningId={}, reason={}",
                    accountOpeningId, kycResponse.getRemarks());
        }

        // Store welcome kit URL if returned by Python
        if (kycResponse.hasWelcomeKit()) {
            opening.setWelcomeKitReference(kycResponse.resolveWelcomeKitUrl());
            log.info("OcrKyc: Welcome kit URL saved for accountOpeningId={}: {}",
                    accountOpeningId, kycResponse.resolveWelcomeKitUrl());
        }

        requestRepository.save(opening);

        // ── 9. Return combined result ──────────────────────────────────────
        return OcrKycResult.builder()
                .accountOpeningId(accountOpeningId)
                .documentId(documentId)
                .ocrSuccess(ocrResponse.isSuccess())
                .ocrConfidence(ocrResponse.getConfidence())
                .extractedName(ocrResponse.getExtractedName())
                .extractedDob(ocrResponse.getExtractedDob())
                .extractedAddress(ocrResponse.getExtractedAddress())
                .extractedDocumentNumber(ocrResponse.getPrimaryDocumentNumber())
                .kycVerified(kycResponse.isVerified())
                .kycAmlClean(kycResponse.isAmlClean())
                .kycRiskScore(kycResponse.getRiskScore())
                .kycStatus(kycResponse.getStatus())
                .kycRemarks(kycResponse.getRemarks())
                .kycApproved(kycResponse.isApproved())
                .welcomeKitUrl(kycResponse.resolveWelcomeKitUrl())
                .accountOpeningStatus(opening.getStatus().name())
                .build();
    }

    // ─────────────────────────────────────────────────────────────────────
    //  STANDALONE: OCR only (no KYC) — for document re-scan or preview
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Runs OCR only on an uploaded document without triggering KYC verification.
     * Useful for previewing extracted fields before submission.
     *
     * @param file         the KYC document
     * @param documentType AADHAAR | PAN | DRIVING_LICENSE | RATION_CARD
     * @param accountOpeningId for traceability
     * @return OcrResponse with extracted fields
     */
    public OcrResponse runOcrOnly(MultipartFile file, String documentType,
                                  Long accountOpeningId) throws IOException {
        log.info("OcrKyc: Running OCR-only for accountOpeningId={}, docType={}", accountOpeningId, documentType);

        OcrRequest ocrRequest = OcrRequest.builder()
                .fileBytes(file.getBytes())
                .fileName(file.getOriginalFilename() != null ? file.getOriginalFilename() : "doc.jpg")
                .contentType(file.getContentType())
                .docType(OcrServiceClient.toPythonDocType(documentType))
                .accountOpeningId(String.valueOf(accountOpeningId))
                .build();

        return ocrServiceClient.extractFields(ocrRequest);
    }

    // ─────────────────────────────────────────────────────────────────────
    //  STANDALONE: KYC only (no OCR) — for manual data entry path
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Runs KYC verification only, using manually provided data (no OCR).
     * Used when frontend submits KYC data directly via POST /api/kyc/verify.
     *
     * @param accountOpeningId the account opening request ID
     * @return KycVerifyResponse
     */
    @Transactional
    public KycVerifyResponse runKycOnly(Long accountOpeningId) {
        log.info("OcrKyc: Running KYC-only for accountOpeningId={}", accountOpeningId);

        AccountOpeningRequest opening = requestRepository.findById(accountOpeningId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Account opening request not found: " + accountOpeningId));

        KycVerifyRequest kycRequest = buildKycRequest(opening, null, accountOpeningId);
        KycVerifyResponse kycResponse = kycClient.verifyKyc(kycRequest);

        if (kycResponse.isApproved()) {
            opening.setStatus(AccountOpeningStatus.KYC_VERIFIED);
        } else {
            opening.setStatus(AccountOpeningStatus.KYC_PENDING);
        }
        requestRepository.save(opening);

        return kycResponse;
    }

    // ─────────────────────────────────────────────────────────────────────
    //  PRIVATE HELPERS
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Builds the KycVerifyRequest from the AccountOpeningRequest + OCR-extracted fields.
     *
     * Priority for each field:
     *   1. User profile data (most reliable — entered at registration)
     *   2. OCR-extracted data (from document scan)
     *   3. Safe defaults where Python service requires non-null values
     */
    private KycVerifyRequest buildKycRequest(AccountOpeningRequest opening,
                                              OcrResponse ocrResponse,
                                              Long accountOpeningId) {
        User user = opening.getUser();

        String firstName = user != null ? user.getFirstName() : "Customer";
        String lastName  = user != null ? user.getLastName()  : "User";
        String mobile    = user != null ? user.getMobileNumber() : null;
        String email     = user != null ? user.getEmail() : null;

        // Supplement from OCR if available
        String extractedName = (ocrResponse != null) ? ocrResponse.getExtractedName() : null;
        String pincode       = (ocrResponse != null) ? ocrResponse.getPincode() : null;

        // Derive income/deposit from account opening data
        Long depositAmount = opening.getInitialFundingAmount() != null
                ? opening.getInitialFundingAmount().longValue()
                : 0L;

        return KycVerifyRequest.builder()
                .accountOpeningId("ACC-" + accountOpeningId)
                .firstName(firstName)
                .lastName(lastName)
                .mobile(mobile)
                .email(email)
                .pincode(pincode != null ? pincode : "000000")
                .occupation("salaried")          // Default; can be extended via BasicDetailsRequest
                .income(500000L)                  // Default; can be extended
                .depositAmount(depositAmount)
                .build();
    }
}
