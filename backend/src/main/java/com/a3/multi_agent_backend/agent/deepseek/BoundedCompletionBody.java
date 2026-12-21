package com.a3.multi_agent_backend.agent.deepseek;

import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.ModelGateway.GatewayException;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Bounds buffered response bytes, including events and tool arguments. */
final class BoundedCompletionBody implements HttpResponse.BodySubscriber<String> {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final CompletableFuture<String> completed = new CompletableFuture<>();
    private Flow.Subscription subscription;

    @Override
    public CompletionStage<String> getBody() {
        return completed;
    }

    @Override
    public void onSubscribe(Flow.Subscription next) {
        subscription = next;
        subscription.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> buffers) {
        for (ByteBuffer buffer : buffers) {
            if (buffer.remaining() > MAX_BYTES - bytes.size()) {
                completed.completeExceptionally(new GatewayException(Failure.INVALID_MODEL_RESPONSE));
                subscription.cancel();
                return;
            }
            var chunk = new byte[buffer.remaining()];
            buffer.get(chunk);
            bytes.writeBytes(chunk);
        }
        subscription.request(1);
    }

    @Override
    public void onError(Throwable failure) {
        completed.completeExceptionally(failure);
    }

    @Override
    public void onComplete() {
        try {
            completed.complete(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString());
        } catch (CharacterCodingException invalid) {
            completed.completeExceptionally(new GatewayException(Failure.INVALID_MODEL_RESPONSE));
        }
    }
}
