package com.devops.eksportal.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * OpenAPI 3 contract for the portal API.
 *
 * <ul>
 *   <li>JSON: {@code /v3/api-docs}</li>
 *   <li>Swagger UI: {@code /swagger-ui.html}</li>
 * </ul>
 *
 * Swagger UI is a developer conveniences only; production disables it unless
 * {@code SPRINGDOC_ENABLED=true} is set explicitly.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI eksDevopsPortalOpenApi(@Value("${devops.aws.region:af-south-1}") String awsRegion,
                                          @Value("${devops.eks.default-cluster:eks-enterprise-cluster}") String cluster) {
        String description = """
                Every mutation is a GitOps change: the portal rewrites the per-environment Helm values file
                (`values-{env}.yaml`), commits it to GitHub and lets ArgoCD reconcile EKS. It never applies
                manifests directly.

                **Environments:** dev · dev-1 · dev-2 · dev-3 (sandbox) · sit · uat · hotfix · prod

                **Security headers:** send `X-Actor` so audit lines carry the developer identity, and
                `X-Request-Id` to correlate calls with ALB/ingress logs.

                Region: %s · default cluster: %s
                """.formatted(awsRegion, cluster);

        return new OpenAPI()
                .info(new Info()
                        .title("EKS Deployment Management Portal API")
                        .version("1.0.0")
                        .summary("ALB ingress, ACM certificates, image history and rollback for AWS EKS")
                        .description(description)
                        .contact(new Contact()
                                .name("Platform Engineering")
                                .email("platform-engineering@enterprise.io")
                                .url("https://github.com/enterprise-org/eks-deployment-management-tool"))
                        .license(new License().name("Internal use only")))
                .servers(List.of(
                        new Server().url("/").description("Current host"),
                        new Server().url("http://localhost:8080").description("Local backend (mvn spring-boot:run)")
                ))
                .tags(List.of(
                        new Tag().name("Environments").description("Environment catalogue and cluster mapping"),
                        new Tag().name("Services").description("Running images, five-rollout history from EKS, rollback and actuator health"),
                        new Tag().name("Ingress").description("AWS ALB ingress written into Helm values"),
                        new Tag().name("Certificates").description("AWS Certificate Manager requests and DNS validation"),
                        new Tag().name("Repositories").description("Onboarding microservices, frontends and monoliths"),
                        new Tag().name("Delivery").description("GitHub Actions runs and ArgoCD sync state"),
                        new Tag().name("Clusters").description("EKS control planes (AWS EKS API)"),
                        new Tag().name("Portal").description("Portal configuration and runtime mode")
                ))
                .components(new Components()
                        .addSecuritySchemes("developerIdentity", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-Actor")
                                .description("Developer email or username recorded in the AUDIT log")))
                .addSecurityItem(new SecurityRequirement().addList("developerIdentity"));
    }

    /**
     * Documents the operational headers on every operation so consumers see them in Swagger UI.
     */
    @Bean
    public GlobalOpenApiCustomizer operationalHeadersCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
                operation.addParametersItem(new Parameter()
                        .in(Parameter.In.HEADER)
                        .name("X-Actor")
                        .required(false)
                        .description("Developer identity (email/username) recorded in the AUDIT log"));
                operation.addParametersItem(new Parameter()
                        .in(Parameter.In.HEADER)
                        .name("X-Request-Id")
                        .required(false)
                        .description("Correlation id; echoed back in the response header and request log"));
            }));
        };
    }
}
