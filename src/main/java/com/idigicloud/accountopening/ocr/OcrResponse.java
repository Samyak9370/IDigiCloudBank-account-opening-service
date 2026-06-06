package com.idigicloud.accountopening.ocr;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Response DTO received from the Python OCR service.
 * Python endpoint: POST https://idigi-ocr-service.onrender.com/ocr/single
 *
 * The Python service returns extracted fields, confidence scores,
 * and a raw OCR payload. Field names may vary by doc_type.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OcrResponse {

    /** Whether OCR extraction was successful */
    private boolean success;

    /** The doc_type that was processed */
    @JsonProperty("doc_type")
    private String docType;

    /** Overall OCR confidence score (0.0 – 1.0) */
    private Double confidence;

    /** Extracted full name */
    @JsonProperty("name")
    private String extractedName;

    /** Extracted date of birth (format may vary: DD/MM/YYYY, DD-MM-YYYY, etc.) */
    @JsonProperty("date_of_birth")
    private String extractedDob;

    /** Extracted address */
    @JsonProperty("address")
    private String extractedAddress;

    /** Extracted Aadhaar number */
    @JsonProperty("aadhaar_number")
    private String aadhaarNumber;

    /** Extracted PAN number */
    @JsonProperty("pan_number")
    private String panNumber;

    /** Extracted driving licence number */
    @JsonProperty("licence_number")
    private String licenceNumber;

    /** Extracted ration card number */
    @JsonProperty("ration_card_number")
    private String rationCardNumber;

    /** Extracted gender */
    private String gender;

    /** Extracted pincode from address */
    private String pincode;

    /** Raw OCR payload — all fields returned by Python (for debug / audit) */
    @JsonProperty("ocr_payload")
    private Map<String, Object> ocrPayload;

    /** Error message if OCR failed */
    private String error;

    // ─── Convenience helpers ───────────────────────────────────────────

    /**
     * Returns the primary document ID number based on doc_type.
     */
    public String getPrimaryDocumentNumber() {
        if (aadhaarNumber != null && !aadhaarNumber.isBlank()) return aadhaarNumber;
        if (panNumber      != null && !panNumber.isBlank())      return panNumber;
        if (licenceNumber  != null && !licenceNumber.isBlank())  return licenceNumber;
        if (rationCardNumber != null && !rationCardNumber.isBlank()) return rationCardNumber;
        return null;
    }

    /**
     * Returns true if OCR extracted at minimum a name and document number.
     */
    public boolean hasMinimumFields() {
        return extractedName != null && !extractedName.isBlank()
                && getPrimaryDocumentNumber() != null;
    }
}
