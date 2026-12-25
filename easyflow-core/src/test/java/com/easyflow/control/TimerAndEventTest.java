package com.easyflow.control;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TimerAndEventTest {

    private static class SinkNode extends Node<Void, String> {
        final AtomicInteger count = new AtomicInteger();
        @Override public Void prep(FlowContext<?> shared) { return null; }
        @Override public String exec(Void prepRes) { count.incrementAndGet(); return "default"; }
        @Override public String post(FlowContext<?> shared, Void prepRes, String execRes) {
            return execRes;
        }
    }

    @Test
    @DisplayName("TimerNode with short delay waits inline and routes default")
    void timerInlineWait() throws Exception {
        TimerNode t = new TimerNode(Duration.ofMillis(5))
                .setInlineThreshold(Duration.ofSeconds(1));
        FlowContext<Object> shared = new FlowContext<>(null);
        assertEquals("default", t._run(shared));
    }

    @Test
    @DisplayName("TimerNode with long delay pauses PausableFlow and sets RESUME_AT_KEY")
    void timerPausesLongWait() throws Exception {
        TimerNode t = new TimerNode(Duration.ofSeconds(60))
                .setInlineThreshold(Duration.ofSeconds(1));
        SinkNode after = new SinkNode();

        PausableFlow pf = new PausableFlow("flow-1");
        pf.registerNode("timer", t);
        pf.registerNode("after", after);
        t.next(after);

        FlowContext<Object> shared = new FlowContext<>(null);
        pf._run(shared);

        assertEquals("pause", pf.getLastAction());
        assertNotNull(shared.get(TimerNode.RESUME_AT_KEY));
        assertEquals(0, after.count.get());
    }

    @Test
    @DisplayName("EventWaitNode pauses PausableFlow and resumes via resumeOnEvent")
    void eventPauseAndResume() throws Exception {
        EventWaitNode wait = new EventWaitNode("human.reply");
        SinkNode after = new SinkNode();

        PausableFlow pf = new PausableFlow("flow-2");
        pf.registerNode("wait", wait);
        pf.registerNode("after", after);
        wait.next(after);

        FlowContext<Object> shared = new FlowContext<>(null);
        pf._run(shared);

        assertEquals("pause", pf.getLastAction());
        assertEquals("human.reply", shared.get(EventWaitNode.WAITING_EVENT_KEY));
        assertEquals(0, after.count.get());

        pf.resumeOnEvent("human.reply", "payload-xyz");
        assertEquals("payload-xyz", shared.get(EventWaitNode.EVENT_PAYLOAD_KEY));
        assertEquals(1, after.count.get());
    }
}
