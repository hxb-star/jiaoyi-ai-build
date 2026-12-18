package com.jiaoyi.support;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import com.jiaoyi.common.TimeSource;

public class MutableClock implements TimeSource {

    private final AtomicReference<Instant> current;

    public MutableClock(Instant initial) {
        this.current = new AtomicReference<>(initial);
    }

    @Override
    public Instant now() {
        return current.get();
    }

    public void set(Instant instant) {
        current.set(instant);
    }

    public void advance(Duration duration) {
        current.updateAndGet(value -> value.plus(duration));
    }
}
