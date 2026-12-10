package com.devops.eksportal.service;

import com.devops.eksportal.config.AwsAccountProperties;
import com.devops.eksportal.config.AwsAccountProperties.AwsAccount;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.service.AwsAccountCatalog.AwsTarget;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The estate spans two AWS accounts: dev, dev-1, dev-2, dev-3, sit, uat and hotfix share the
 * non-production account, production has its own. Every AWS call is account-scoped, so this mapping
 * is the contract the ACM, Route 53 and EKS clients all depend on.
 */
class AwsAccountCatalogTest {

    private static final String PORTAL = "111111111111";
    private static final String NONPROD = "222222222222";
    private static final String PROD = "333333333333";

    @Test
    void mapsEveryNonProductionEnvironmentToTheSharedAccount() {
        AwsAccountCatalog catalog = catalog(twoAccountTopology());

        for (String slug : List.of("dev", "dev-1", "dev-2", "dev-3", "sit", "uat", "hotfix")) {
            AwsTarget target = catalog.targetFor(slug);
            assertThat(target.accountId()).as(slug).isEqualTo(NONPROD);
            assertThat(target.accountName()).isEqualTo("nonprod");
            assertThat(target.roleArn()).isEqualTo("arn:aws:iam::" + NONPROD + ":role/eks-devops-portal");
            assertThat(target.crossAccount()).isTrue();
        }
    }

    @Test
    void productionHasItsOwnAccount() {
        AwsTarget prod = catalog(twoAccountTopology()).targetFor(EnvironmentName.PROD);

        assertThat(prod.accountId()).isEqualTo(PROD);
        assertThat(prod.accountName()).isEqualTo("prod");
        assertThat(prod.region()).isEqualTo("af-south-1");
        assertThat(prod.label()).isEqualTo("prod");
    }

    @Test
    void queriesOneClientPerAccountNotOnePerEnvironment() {
        List<AwsTarget> accounts = catalog(twoAccountTopology()).distinctAccounts();

        assertThat(accounts).hasSize(2);
        assertThat(accounts.get(0).environment()).isEqualTo(EnvironmentName.DEV);
        assertThat(accounts.get(1).environment()).isEqualTo(EnvironmentName.PROD);
    }

    @Test
    void unmappedEnvironmentFallsBackToThePortalAccountWithItsOwnCredentials() {
        AwsAccountProperties properties = twoAccountTopology();
        properties.getEnvironmentAccounts().remove("hotfix");

        AwsTarget target = catalog(properties).targetFor(EnvironmentName.HOTFIX);

        assertThat(target.accountId()).isEqualTo(PORTAL);
        assertThat(target.crossAccount()).isFalse();
        assertThat(target.label()).isEqualTo("portal");
    }

    @Test
    void unknownAccountNameFallsBackInsteadOfFailingEveryRequest() {
        AwsAccountProperties properties = twoAccountTopology();
        properties.getEnvironmentAccounts().put("uat", "europe");

        AwsTarget target = catalog(properties).targetFor(EnvironmentName.UAT);

        assertThat(target.accountId()).isEqualTo(PORTAL);
        assertThat(target.roleArn()).isEmpty();
        assertThat(target.label()).isEqualTo("portal");
    }

    @Test
    void anAccountCanOverrideItsRegion() {
        AwsAccountProperties properties = twoAccountTopology();
        properties.getAccounts().get("prod").setRegion("eu-west-1");

        assertThat(catalog(properties).targetFor(EnvironmentName.PROD).region()).isEqualTo("eu-west-1");
        // The non-production account keeps the global default.
        assertThat(catalog(properties).targetFor(EnvironmentName.DEV).region()).isEqualTo("af-south-1");
    }

    @Test
    void aSingleAccountInstallationNeedsNoConfiguration() {
        AwsAccountProperties properties = new AwsAccountProperties();
        properties.setPortalAccountId(PORTAL);

        AwsAccountCatalog catalog = catalog(properties);

        assertThat(catalog.distinctAccounts()).hasSize(1);
        assertThat(catalog.targetFor(EnvironmentName.PROD).accountId()).isEqualTo(PORTAL);
        assertThat(catalog.targetFor(EnvironmentName.DEV).crossAccount()).isFalse();
    }

    private static AwsAccountCatalog catalog(AwsAccountProperties properties) {
        return new AwsAccountCatalog(properties);
    }

    private static AwsAccountProperties twoAccountTopology() {
        AwsAccountProperties properties = new AwsAccountProperties();
        properties.setRegion("af-south-1");
        properties.setPortalAccountId(PORTAL);

        AwsAccount nonprod = new AwsAccount();
        nonprod.setAccountId(NONPROD);
        nonprod.setRoleArn("arn:aws:iam::" + NONPROD + ":role/eks-devops-portal");
        nonprod.setDescription("Non-production");

        AwsAccount prod = new AwsAccount();
        prod.setAccountId(PROD);
        prod.setRoleArn("arn:aws:iam::" + PROD + ":role/eks-devops-portal");
        prod.setDescription("Production");

        properties.getAccounts().put("nonprod", nonprod);
        properties.getAccounts().put("prod", prod);
        for (String slug : List.of("dev", "dev-1", "dev-2", "dev-3", "sit", "uat", "hotfix")) {
            properties.getEnvironmentAccounts().put(slug, "nonprod");
        }
        properties.getEnvironmentAccounts().put("prod", "prod");
        return properties;
    }
}
