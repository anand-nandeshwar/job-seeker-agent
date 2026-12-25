package com.jobseeker.ai;

import com.jobseeker.config.AgentProperties;

/** @param key null lets the provider's library find its own credentials, such as an environment variable or an `ant auth login` sign-in */
record AiSetup(AgentProperties.Ai config, boolean enabled, String key) {
    /** Keeps the key out of logs. */
    @Override
    public String toString() {
        return "AiSetup[" + config.provider() + ", " + config.model() + ", " + (enabled ? "on" : "off") + "]";
    }
}
