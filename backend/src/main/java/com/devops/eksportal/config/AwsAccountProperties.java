package com.devops.eksportal.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AWS account topology of the estate.
 *
 * <p>The seven non-production environments (dev, dev-1, dev-2, dev-3, sit, uat, hotfix) live in one
 * AWS account and production lives in another, so every AWS call the portal makes is
 * account-scoped: ACM certificates, Route 53 validation zones and EKS control planes are all
 * regional, per-account resources. The portal runs in one account (IRSA) and assumes a role in each
 * environment's account.</p>
 *
 * <pre>
 * devops:
 *   aws:
 *     region: af-south-1
 *     portal-account-id: "111111111111"
 *     accounts:
 *       nonprod:
 *         account-id: "222222222222"
 *         role-arn: arn:aws:iam::222222222222:role/eks-devops-portal
 *       prod:
 *         account-id: "333333333333"
 *         role-arn: arn:aws:iam::333333333333:role/eks-devops-portal
 *     environment-accounts:
 *       dev: nonprod
 *       dev-1: nonprod
 *       dev-2: nonprod
 *       dev-3: nonprod
 *       sit: nonprod
 *       uat: nonprod
 *       hotfix: nonprod
 *       prod: prod
 * </pre>
 *
 * <p>An environment that is not mapped falls back to the portal's own account and credentials, so a
 * single-account installation still works without configuration.</p>
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "devops.aws")
public class AwsAccountProperties {

    /** Region used when a named account does not override it. ACM and EKS are regional. */
    private String region = "af-south-1";

    /** Account the portal itself runs in; the fallback target and the default for unmapped environments. */
    private String portalAccountId = "";

    /** Lifetime of an assumed-role session. Refreshed automatically before it expires. */
    private int assumeRoleSessionMinutes = 50;

    /** Named AWS accounts, keyed by the name used in {@link #environmentAccounts}. */
    private Map<String, AwsAccount> accounts = new LinkedHashMap<>();

    /** Environment slug (dev, dev-1, prod, …) to account name. */
    private Map<String, String> environmentAccounts = new LinkedHashMap<>();

    @Getter
    @Setter
    public static class AwsAccount {

        /** Twelve-digit AWS account id, used for display and to make the target explicit in logs. */
        private String accountId = "";

        /** Cross-account role the portal assumes. Empty = use the portal's own credentials. */
        private String roleArn = "";

        /** Optional region override; defaults to {@code devops.aws.region}. */
        private String region = "";

        private String description = "";
    }
}
