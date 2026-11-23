package com.payplatform.payment.service;

import com.payplatform.core.error.PlatformException;
import org.springframework.http.HttpStatus;

public class CaptureDeclinedException extends PlatformException {

    private final String declineCode;

    public CaptureDeclinedException(String declineCode, String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CAPTURE_DECLINED", "Capture declined: " + message);
        this.declineCode = declineCode;
    }

    public String declineCode() {
        return declineCode;
    }
}
