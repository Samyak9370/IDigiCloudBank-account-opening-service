package com.idigicloud.accountopening.kyc;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO sent to the Python KYC Verify service.
 * Python endpoint: POST https://idigi-kyc-service.onrender.com/kyc/verify
 * Content-Type: application/json
 *
 * Matches the exact JSON field names expected by the Python service.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class KycVerifyRequest {

    /** Account opening ID for traceability (e.g., "ACC-2024-001" or numeric string) */
    @JsonProperty("accountOpeningId")
    private String accountOpeningId;

    @JsonProperty("firstName")
    private String firstName;

    @JsonProperty("lastName")
    private String lastName;

    /** Format: YYYY-MM-DD (e.g., "1990-05-15") */
    @JsonProperty("dateOfBirth")
    private String dateOfBirth;

    /** Annual income in INR (e.g., 600000) */
    @JsonProperty("income")
    private Long income;

    /** Initial deposit amount in INR (e.g., 50000) */
    @JsonProperty("depositAmount")
    private Long depositAmount;

    /** 10-digit mobile number without country code (e.g., "9876543210") */
    @JsonProperty("mobile")
    private String mobile;

    @JsonProperty("email")
    private String email;

    /** 6-digit postal/PIN code (e.g., "400001") */
    @JsonProperty("pincode")
    private String pincode;

    /** Occupation type: salaried | self_employed | business | retired | student */
    @JsonProperty("occupation")
    private String occupation;

    // ─── Additional fields used internally (not sent to Python unless set) ────

    /** Aadhaar number — used for internal tracking, may be part of OCR output */
    private transient String aadhaarNumber;

    /** PAN number — used for internal tracking */
    private transient String panNumber;

    /** Document type — used internally for OCR routing */
    private transient String documentType;

    /** Document file path — used internally for OCR routing */
    private transient String documentPath;
}
