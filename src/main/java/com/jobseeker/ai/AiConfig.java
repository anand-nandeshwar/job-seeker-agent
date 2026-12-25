package com.jobseeker.ai;

import com.jobseeker.config.AgentProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AiConfig {
    @Bean
    AiClient aiClient(AgentProperties properties) {
        return switch (properties.ai().provider()) {
            case CLAUDE -> new AnthropicAiClient(properties.ai());
            case OPENAI -> new OpenAiClient(properties.ai());
        };
    }
}
