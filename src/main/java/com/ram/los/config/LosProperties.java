package com.ram.los.config;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "los")
public record LosProperties(Map<String, ClientConfig> clients) {

    public record ClientConfig(
            String product,
            String trackStartStage,
            String gateStage,
            double maxFoir,
            double maxLtv,
            List<String> tracks,
            List<StageConfig> stages) {}

    public record StageConfig(String name, String role) {}
}