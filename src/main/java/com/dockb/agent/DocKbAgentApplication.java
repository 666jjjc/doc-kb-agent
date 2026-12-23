package com.dockb.agent;

import com.dockb.agent.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class DocKbAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocKbAgentApplication.class, args);
    }
}
