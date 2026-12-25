package com.jobseeker.ai;

import com.jobseeker.config.AgentProperties;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What every provider shares: the on/off switch, the token limit per run, and one kind of failure. */
abstract class MeteredAiClient implements AiClient {
    private static final Logger log = LoggerFactory.getLogger(MeteredAiClient.class);

    protected final AgentProperties.Ai config;
    /** Null when the library finds its own credentials. */
    protected final String key;
    /** Null for the library's own time limit and retries; set for a quick test. */
    protected final Duration timeout;
    private final boolean enabled;
    private final Meter meter;

    MeteredAiClient(AiSetup setup, Meter meter, Duration timeout) {
        this.config = setup.config();
        this.key = setup.key();
        this.enabled = setup.enabled();
        this.meter = meter;
        this.timeout = timeout;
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
        meter.restart();
    }

    @Override
    public Usage usage() {
        return new Usage(meter.input.get(), meter.output.get(), meter.searches.get(), config.maxTokensPerRun());
    }

    protected void record(long inputTokens, long outputTokens, long webSearches) {
        meter.input.addAndGet(inputTokens);
        meter.output.addAndGet(outputTokens);
        meter.searches.addAndGet(webSearches);
    }

    protected interface Call<T> {
        T run();
    }

    protected <T> T call(String what, Call<T> body) {
        if (!enabled) throw new AiUnavailableException(name() + " is not configured");
        if (meter.input.get() + meter.output.get() >= config.maxTokensPerRun()) {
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
