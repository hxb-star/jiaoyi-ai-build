package com.jiaoyi.bid;

public class InvalidBidPayloadException extends RuntimeException {

    public InvalidBidPayloadException(String message) {
        super(message);
    }

    public InvalidBidPayloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
