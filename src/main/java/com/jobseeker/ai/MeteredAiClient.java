package com.jobseeker.ai;

import com.jobseeker.common.Texts;
import com.jobseeker.config.AgentProperties;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What every provider shares: the on/off switch, the token limit per run, and one kind of failure. */
abstract class MeteredAiClient implements AiClient {
    private static final Logger log = LoggerFactory.getLogger(MeteredAiClient.class);

    protected final AgentProperties.Ai config;
    private final boolean enabled;
    private final AtomicLong input = new AtomicLong();
    private final AtomicLong output = new AtomicLong();
    private final AtomicLong searches = new AtomicLong();

    /** @param keyVariables environment variables that switch the client on in AUTO mode */
    MeteredAiClient(AgentProperties.Ai config, String... keyVariables) {
        this.config = config;
        this.enabled = switch (config.mode()) {
            case ON -> true;
            case OFF -> false;
            case AUTO -> Arrays.stream(keyVariables).anyMatch(k -> !Texts.blank(System.getenv(k)));
        };
        log.info("{} is {} (model {})", name(), enabled ? "on" : "off; rule-based analysis only", config.model());
    }

    @Override
    public String name() {
        return config.provider().label;
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public void startMeter() {
        input.set(0);
        output.set(0);
        searches.set(0);
    }

    @Override
    public Usage usage() {
        return new Usage(input.get(), output.get(), searches.get(), config.maxTokensPerRun());
    }

    protected void record(long inputTokens, long outputTokens, long webSearches) {
        input.addAndGet(inputTokens);
        output.addAndGet(outputTokens);
        searches.addAndGet(webSearches);
    }

    protected interface Call<T> {
        T run();
    }

    protected <T> T call(String what, Call<T> body) {
        if (!enabled) throw new AiUnavailableException(name() + " is not configured");
        if (input.get() + output.get() >= config.maxTokensPerRun()) {
            throw new AiUnavailableException("The token limit for this run is used up");
        }
        try {
            return body.run();
        } catch (AiUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            String message = name() + " " + reason(e);
            log.warn("{} failed: {} ({})", what, message, e.getClass().getSimpleName());
            throw new AiUnavailableException(message, e);
        }
    }

    /** Says in words what went wrong, to follow the provider's name. Rethrows anything that is not the provider's. */
    protected abstract String reason(RuntimeException e);
}
