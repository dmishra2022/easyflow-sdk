package com.easyflow.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@link AuditSink} that fans every event out to a mutable list of
 * delegates. Each delegate is called in registration order. Exceptions
 * from a delegate are logged and swallowed so one broken sink cannot
 * stop the others from receiving the event.
 */
public final class CompositeAuditSink implements AuditSink {
    private static final Logger log = LoggerFactory.getLogger(CompositeAuditSink.class);

    private final List<AuditSink> delegates = new CopyOnWriteArrayList<>();

    public CompositeAuditSink() {}

    public CompositeAuditSink(Collection<? extends AuditSink> delegates) {
        if (delegates != null) {
            for (AuditSink s : delegates) if (s != null) this.delegates.add(s);
        }
    }

    public void add(AuditSink sink) {
        if (sink != null) delegates.add(sink);
    }

    public void remove(AuditSink sink) { delegates.remove(sink); }

    public List<AuditSink> delegates() {
        return Collections.unmodifiableList(new ArrayList<>(delegates));
    }

    public int size() { return delegates.size(); }

    @Override
    public void onEvent(AuditEvent event) {
        for (AuditSink s : delegates) {
            try {
                s.onEvent(event);
            } catch (Throwable t) {
                log.warn("AuditSink {} failed on event {}", s.getClass().getName(), event.type(), t);
            }
        }
    }
}
