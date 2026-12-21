package com.github.cristianrb.smartnews.service.analytics;

import org.springframework.ai.chat.metadata.Usage;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.function.Function;
import java.util.function.Supplier;

/** Count HTTP attempts on the calling thread, without collecting prompts or headers. */
@Component
public class AiMeter implements RestClientCustomizer {
    private final AnalyticsRecorder recorder;
    private final ThreadLocal<Integer> attempts = new ThreadLocal<>();

    public AiMeter(AnalyticsRecorder recorder) {
        this.recorder = recorder;
    }

    @Override
    public void customize(RestClient.Builder builder) {
        builder.requestInterceptor((request, body, execution) -> {
            Integer count = attempts.get();
            if (count != null) attempts.set(count + 1);
            return execution.execute(request, body);
        });
    }

    public <T> T measure(String operation, String model, Supplier<T> request, Function<T, Usage> metadata) {
        long start = System.nanoTime();
        attempts.set(0);
        Usage usage = null;
        boolean failed = true;
        try {
            T response = request.get();
            if (response != null) {
                usage = metadata.apply(response);
                failed = false;
            }
            return response;
        } finally {
            int retries = Math.max(0, attempts.get() - 1);
            attempts.remove();
            Integer input = usage == null ? null : usage.getPromptTokens();
            Integer output = usage == null ? null : usage.getCompletionTokens();
            if ("embedding".equals(operation)) output = 0;
            if (input != null && input == 0) input = null;
            recorder.usage(operation, model, input, output, retries, start, failed);
        }
    }
}
