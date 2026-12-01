package com.app.leafmeeting.services;

public class ApiNotImplementedException extends RuntimeException {

    public ApiNotImplementedException(String endpoint) {
        super("The endpoint contract exists, but its service implementation is not available yet: "
                + endpoint);
    }
}
