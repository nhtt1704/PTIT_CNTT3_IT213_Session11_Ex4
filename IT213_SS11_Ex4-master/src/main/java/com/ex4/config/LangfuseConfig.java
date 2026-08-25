package com.ex4.config;

import com.langfuse.LangfuseClient;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "langfuse")
@Data
public class LangfuseConfig {

    private String host;
    private String publicKey;
    private String secretKey;
    private boolean enabled = true;

    @Bean
    public LangfuseClient langfuseClient() {
        if (!enabled) {
            return null;
        }
        return new LangfuseClient(
            publicKey,
            secretKey,
            host
        );
    }
}
