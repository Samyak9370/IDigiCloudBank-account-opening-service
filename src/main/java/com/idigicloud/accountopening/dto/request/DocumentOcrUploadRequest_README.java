package com.idigicloud.accountopening.dto.request;

/**
 * This class is intentionally kept as a note/placeholder.
 *
 * The actual document upload with OCR uses:
 *   - POST /api/document/upload  (multipart/form-data)
 *   - Handled by UiBridgeController.uploadDocument(...)
 *
 * The multipart fields are:
 *   file               — MultipartFile (the KYC document)
 *   documentType       — AADHAAR | PAN | DRIVING_LICENSE | RATION_CARD
 *   documentCategory   — ID_PROOF | ADDRESS_PROOF
 *   customerId         — CBS customer ID (optional)
 *   accountOpeningId   — Long (required to link document to request)
 *
 * See: UiBridgeController.uploadDocument for the full implementation.
 */
// No separate DTO class needed — UiBridgeController uses @RequestParam directly
// for multipart fields. This file is kept as architecture documentation only.
