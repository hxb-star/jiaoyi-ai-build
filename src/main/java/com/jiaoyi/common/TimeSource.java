package com.jiaoyi.common;

import java.time.Instant;

/**
 * Authoritative business clock. Production uses the database clock (UTC);
 * tests replace it with a mutable clock.
 */
public interface TimeSource {

    Instant now();
}
