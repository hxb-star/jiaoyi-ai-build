package com.jiaoyi.bid;

public class BidDecryptionException extends RuntimeException {

    public BidDecryptionException(String message, Throwable cause) {
        super(message, cause);
    }

    public BidDecryptionException(String message) {
        super(message);
    }
}
