package com.roulette.food_app.config;

import org.apache.coyote.http11.Http11NioProtocol;
import org.apache.tomcat.util.net.NioChannel;
import org.apache.tomcat.util.net.NioEndpoint;
import org.apache.tomcat.util.net.SocketEvent;
import org.apache.tomcat.util.net.SocketProcessorBase;
import org.apache.tomcat.util.net.SocketWrapperBase;

/**
 * Tomcat's normal HTTP connector, which also remembers when a request began to wait for a thread
 * (UC-045). Tomcat itself starts its clock only when a thread takes the request.
 *
 * <p>The time is noted in the task that Tomcat puts in the queue, so the thread pool and its
 * metrics stay as they are.
 */
public class QueueTimingProtocol extends Http11NioProtocol {

    private static final ThreadLocal<Long> QUEUED_AT = new ThreadLocal<>();

    /** Tomcat creates the protocol by the name of its class. */
    public QueueTimingProtocol() {
        super(new QueueTimingEndpoint());
    }

    /**
     * When the request of this thread began to wait, as {@link System#nanoTime()}, or now if that
     * is unknown. Only the first call gets the time: a thread can go on with the next request of
     * the same connection, which has not waited in the queue.
     */
    static long takeQueuedAt() {
        Long queuedAt = QUEUED_AT.get();
        QUEUED_AT.remove();
        return queuedAt == null ? System.nanoTime() : queuedAt;
    }

    private static class QueueTimingEndpoint extends NioEndpoint {

        @Override
        protected SocketProcessorBase<NioChannel> createSocketProcessor(
                SocketWrapperBase<NioChannel> socket, SocketEvent event) {
            return new TimedTask(socket, event);
        }

        private class TimedTask extends SocketProcessor {

            // No initial value: the constructor of the superclass calls reset, which sets it
            private long queuedAt;

            TimedTask(SocketWrapperBase<NioChannel> socket, SocketEvent event) {
                super(socket, event);
            }

            /** Tomcat uses its tasks again, and calls this right before it queues one. */
            @Override
            public void reset(SocketWrapperBase<NioChannel> socket, SocketEvent event) {
                super.reset(socket, event);
                queuedAt = System.nanoTime();
            }

            @Override
            protected void doRun() {
                QUEUED_AT.set(queuedAt);
                try {
                    super.doRun();
                } finally {
                    QUEUED_AT.remove();
                }
            }
        }
    }
}
