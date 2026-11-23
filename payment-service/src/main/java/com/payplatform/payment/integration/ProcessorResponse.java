package com.payplatform.payment.integration;

public record ProcessorResponse(boolean approved, String processorReference, String declineCode, String message) {

    public static ProcessorResponse approved(String processorReference) {
        return new ProcessorResponse(true, processorReference, null, null);
    }

    public static ProcessorResponse declined(String declineCode, String message) {
        return new ProcessorResponse(false, null, declineCode, message);
    }
}
