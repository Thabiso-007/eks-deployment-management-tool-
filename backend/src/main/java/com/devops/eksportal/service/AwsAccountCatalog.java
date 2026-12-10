package com.devops.eksportal.service;

import com.devops.eksportal.config.AwsAccountProperties;
import com.devops.eksportal.config.AwsAccountProperties.AwsAccount;
import com.devops.eksportal.model.EnvironmentName;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves which AWS account an environment belongs to.
 *
 * <p>Nothing in the portal talks to "AWS" in the abstract: a certificate is requested in the account
 * that owns the environment, a validation CNAME is written to that account's Route 53 zone, and the
 * EKS inventory is read from each account in turn. This catalogue is the single place that mapping
 * lives, so the UI, the ACM client and the EKS client can never disagree about the target.</p>
 */
@Slf4j
@Service
public class AwsAccountCatalog {

    /** The AWS account (and role) an environment is served from. */
    public record AwsTarget(
            EnvironmentName environment,
            String accountName,
            String accountId,
            String region,
            String roleArn,
            boolean crossAccount
    ) {
        /**
         * UI label: the configured account name (nonprod / prod), or "portal" when the environment
         * is served from the portal's own account — the account id is shown next to it.
         */
        public String label() {
            return accountName != null && !accountName.isBlank() ? accountName : "portal";
        }

        /** Stable key used to group environments that share an account. */
        public String key() {
            return label() + "|" + accountId + "|" + region + "|" + roleArn;
        }

        public String describe() {
            String account = accountId.isBlank() ? "portal credentials" : accountId;
            return label() + " account " + account + " (" + region + ")";
        }
    }

    private final AwsAccountProperties properties;
    private final Map<EnvironmentName, AwsTarget> targets = new EnumMap<>(EnvironmentName.class);

    public AwsAccountCatalog(AwsAccountProperties properties) {
        this.properties = properties;
        for (EnvironmentName environment : EnvironmentName.values()) {
            AwsTarget target = resolve(environment);
            targets.put(environment, target);
            log.debug("AWS target env={} account={} id={} region={} assumeRole={}",
                    environment.getSlug(), target.label(), target.accountId(), target.region(),
                    target.crossAccount());
        }
        log.info("AWS accounts in use: {}", distinctAccounts().stream()
                .map(AwsTarget::describe)
                .toList());
    }

    public AwsTarget targetFor(EnvironmentName environment) {
        return targets.get(environment);
    }

    public AwsTarget targetFor(String environmentSlug) {
        return targetFor(EnvironmentName.fromSlug(environmentSlug));
    }

    /**
     * One target per AWS account, in environment order — the EKS inventory and the certificate
     * listing iterate this so an account is queried once, not once per environment.
     */
    public List<AwsTarget> distinctAccounts() {
        Map<String, AwsTarget> unique = new LinkedHashMap<>();
        for (EnvironmentName environment : EnvironmentName.values()) {
            AwsTarget target = targets.get(environment);
            unique.putIfAbsent(target.key(), target);
        }
        return new ArrayList<>(unique.values());
    }

    private AwsTarget resolve(EnvironmentName environment) {
        String accountName = lookup(properties.getEnvironmentAccounts(), environment.getSlug());
        AwsAccount account = accountName == null ? null : lookup(properties.getAccounts(), accountName);

        if (accountName != null && account == null) {
            log.warn("Environment {} is mapped to unknown AWS account '{}' — falling back to the portal account",
                    environment.getSlug(), accountName);
            accountName = null;
        }

        String accountId = account == null ? "" : text(account.getAccountId());
        if (accountId.isBlank()) {
            accountId = text(properties.getPortalAccountId());
        }
        String roleArn = account == null ? "" : text(account.getRoleArn());
        String region = account == null || text(account.getRegion()).isBlank()
                ? text(properties.getRegion())
                : account.getRegion().trim();

        return new AwsTarget(environment, accountName, accountId, region, roleArn, !roleArn.isBlank());
    }

    private static <T> T lookup(Map<String, T> map, String key) {
        if (map == null || map.isEmpty() || key == null) {
            return null;
        }
        T direct = map.get(key);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, T> entry : map.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).equals(key.toLowerCase(Locale.ROOT))) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}
