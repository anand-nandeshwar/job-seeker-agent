package com.jobseeker.ai;

import java.time.Duration;
import org.springframework.stereotype.Component;

/** Always uses the provider, model, key and limit that are set now. */
@Component
public class SwitchingAiClient implements AiClient {
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(45);

    record Probe(boolean ok) {}

    private final AiSettings settings;
    private final Meter meter = new Meter();
    private AiSetup builtFor;
    private MeteredAiClient client;

    public SwitchingAiClient(AiSettings settings) {
        this.settings = settings;
    }

    static MeteredAiClient create(AiSetup setup, Meter meter, Duration timeout) {
        return switch (setup.config().provider()) {
            case CLAUDE -> new AnthropicAiClient(setup, meter, timeout);
            case OPENAI -> new OpenAiClient(setup, meter, timeout);
        };
    }

    private synchronized MeteredAiClient client() {
        AiSetup now = settings.setup();
        if (!now.equals(builtFor)) {
            client = create(now, meter, null);
            builtFor = now;
        }
        return client;
    }

    /**
     * Sends one tiny request with the saved settings, even while AI is switched off.
     *
     * @throws AiUnavailableException saying what is wrong
     */
    public void test() {
        AiSetup s = settings.setup();
        // Its own meter: a search that used up its limit must not make a working key look broken.
        create(new AiSetup(s.config(), true, s.key()), new Meter(), TEST_TIMEOUT)
                .structured("This is a connection test.", "Reply with ok set to true.", Probe.class);
    }

    @Override
    public String name() {
        return client().name();
    }

    @Override
    public boolean enabled() {
        return client().enabled();
    }

    @Override
    public <T> T structured(String system, String user, Class<T> type) {
        return client().structured(system, user, type);
    }

    @Override
    public Research research(String system, String user) {
        return client().research(system, user);
    }

    @Override
    public void startMeter() {
        meter.restart();
    }

    @Override
    public Usage usage() {
        return client().usage();
    }
}
