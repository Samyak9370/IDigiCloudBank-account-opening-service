package com.idigicloud.accountopening.ocr;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Internal wrapper for the Python OCR service request.
 * Python endpoint: POST https://idigi-ocr-service.onrender.com/ocr/single
 * Content-Type: multipart/form-data
 *
 * Fields:
 *   file      — the actual binary file bytes
 *   doc_type  — one of: aadhaar | pan | driving_license | ration_card
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OcrRequest {

    /** Raw bytes of the uploaded KYC document */
    private byte[] fileBytes;

    /** Original file name (e.g., "aadhaar.jpg") */
    private String fileName;

    /** Content-Type of the file, e.g., "image/jpeg", "application/pdf" */
    private String contentType;

    /**
     * Document type in Python OCR format:
     * aadhaar | pan | driving_license | ration_card
     */
    private String docType;

    /** For traceability in logs */
    private String accountOpeningId;
}
