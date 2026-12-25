package com.easyflow.stream;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class BufferedStreamHandleTest {

    @Test
    void chunksEmittedBeforeSubscribeAreReplayed() {
        BufferedStreamHandle<String> h = new BufferedStreamHandle<>();
        h.emit("one");
        h.emit("two");

        List<String> seen = new ArrayList<>();
        h.subscribe(seen::add);

        assertEquals(List.of("one", "two"), seen);
    }

    @Test
    void chunksAfterSubscribeAreForwarded() {
        BufferedStreamHandle<String> h = new BufferedStreamHandle<>();
        List<String> seen = new ArrayList<>();
        h.subscribe(seen::add);

        h.emit("three");
        h.emit("four");

        assertEquals(List.of("three", "four"), seen);
    }

    @Test
    void completeFiresListeners() {
        BufferedStreamHandle<String> h = new BufferedStreamHandle<>();
        AtomicBoolean done = new AtomicBoolean();
        h.onComplete(() -> done.set(true));
        h.complete();
        assertTrue(done.get());
        assertTrue(h.isComplete());
    }

    @Test
    void failForwardsAndMarksComplete() {
        BufferedStreamHandle<String> h = new BufferedStreamHandle<>();
        List<Throwable> errs = new ArrayList<>();
        h.onError(errs::add);
        h.fail(new RuntimeException("boom"));
        assertEquals(1, errs.size());
        assertTrue(h.isComplete());
    }
}
