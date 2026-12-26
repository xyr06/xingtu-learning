package com.a3.multi_agent_backend.agent;

import java.io.*;
import java.net.*;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelDisconnectTest {
    @Test void limitedRetriesRespectCancellationAndDeadline() {
        var attempts=new AtomicInteger();
        var broken=new UncheckedIOException(new EOFException());
        assertThrows(UncheckedIOException.class,()->ModelHttpRetry.exchange(Duration.ofSeconds(3),()->false,t->{
            attempts.incrementAndGet();
            throw broken;
        },AgentModelClients::retryableTransport));
        assertEquals(3,attempts.get());
        for(var cause:java.util.List.of(new javax.net.ssl.SSLException("test"),new UnknownHostException(),
                new ProtocolException(),new InterruptedIOException()))
            assertFalse(AgentModelClients.retryableTransport(new UncheckedIOException(cause)));
        attempts.set(0);
        assertThrows(UncheckedIOException.class,()->ModelHttpRetry.exchange(Duration.ofSeconds(1),()->true,t->{
            attempts.incrementAndGet();
            throw broken;
        },AgentModelClients::retryableTransport));
        assertEquals(1,attempts.get());
        assertThrows(UncheckedIOException.class,()->ModelHttpRetry.exchange(Duration.ofMillis(50),()->false,t->{
            attempts.incrementAndGet();
            throw broken;
        },AgentModelClients::retryableTransport));
        assertEquals(2,attempts.get());
    }
}
