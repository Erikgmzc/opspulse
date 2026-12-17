package com.opspulse.api.model;

public enum EventType {
    SUCCESS,
    WARNING,
    ERROR,
    TIMEOUT,
    INVALID_PAYLOAD;

    public boolean isFailure() {
        return this == ERROR || this == TIMEOUT || this == INVALID_PAYLOAD;
    }
}
