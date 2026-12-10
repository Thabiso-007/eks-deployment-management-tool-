package com.devops.eksportal.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CloudClientsConfig {

    // AWS clients are account-scoped and therefore created by AwsClientFactory, which assumes the
    // role of the environment's account (non-production vs production).

    @Bean
    public RestClient githubRestClient(
            @Value("${devops.github.api-base-url:https://api.github.com}") String baseUrl,
            @Value("${devops.github.token:}") String githubToken) {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Accept", "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28");
        if (githubToken != null && !githubToken.isBlank()) {
            builder.defaultHeader("Authorization", "Bearer " + githubToken);
        }
        return builder.build();
    }

    @Bean
    public RestClient argoCdRestClient(
            @Value("${devops.argocd.server-url}") String serverUrl,
            @Value("${devops.argocd.token:}") String argoToken) {
        RestClient.Builder builder = RestClient.builder().baseUrl(serverUrl);
        if (argoToken != null && !argoToken.isBlank()) {
            builder.defaultHeader("Authorization", "Bearer " + argoToken);
        }
        return builder.build();
    }

    @Bean
    public WebMvcConfigurer corsConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/api/**")
                        .allowedOriginPatterns("*")
                        .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                        .allowedHeaders("*");
            }
        };
    }
}
