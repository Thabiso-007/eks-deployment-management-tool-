package com.devops.eksportal;

import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EnvironmentCatalogTest {

    @Test
    void exposesFourSandboxAndFourPromotionEnvironments() {
        assertThat(EnvironmentName.values()).hasSize(8);
        assertThat(EnvironmentName.fromSlug("dev").isMockEnvironment()).isTrue();
        assertThat(EnvironmentName.fromSlug("dev-3").isMockEnvironment()).isTrue();
        assertThat(EnvironmentName.fromSlug("uat").isMockEnvironment()).isFalse();
        assertThat(EnvironmentName.fromSlug("prod").getEksCluster()).isEqualTo("eks-prod-cluster");
        assertThatThrownBy(() -> EnvironmentName.fromSlug("qa")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesAndDumpsHelmValues() {
        Map<String, Object> parsed = HelmValuesGitOpsService.parse("""
                image:
                  repository: jfrog.example.com/docker-local/payments-api
                  tag: "2.14.3"
                ingress:
                  enabled: true
                """);

        assertThat(parsed).containsKey("image");
        assertThat(parsed).containsKey("ingress");

        String dumped = HelmValuesGitOpsService.dump(parsed);
        assertThat(dumped).contains("2.14.3");
        assertThat(dumped).contains("enabled: true");
    }
}
