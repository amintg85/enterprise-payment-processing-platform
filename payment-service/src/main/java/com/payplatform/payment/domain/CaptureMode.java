package com.payplatform.payment.domain;

public enum CaptureMode {
    /** Capture immediately after a successful authorization. */
    AUTOMATIC,
    /** Leave the payment AUTHORIZED until the merchant captures or voids it. */
    MANUAL
}
