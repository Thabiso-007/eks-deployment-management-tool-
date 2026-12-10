package com.devops.eksportal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Dedicated audit logger for every mutation that touches Git, AWS or the cluster.
 * Lines go to the {@code AUDIT} logger so they can be shipped separately to CloudWatch /
 * OpenSearch and alerted on (rollback in prod, certificate replaced, repo removed).
 */
@Component
public class AuditLog {

    // Deliberately hand-named: every audit line must land on the "AUDIT" logger configured in
    // application.yml, which Lombok's @Slf4j (class name) cannot express.
    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    public void repositoryRegistered(String service, String type, String repoUrl, String valuesPattern) {
        audit.info("repo-registered actor={} service={} type={} repo={} valuesPattern={}",
                actor(), service, type, repoUrl, valuesPattern);
    }

    public void repositoryRemoved(String service, String actor) {
        audit.warn("repo-removed actor={} service={}", actor, service);
    }

    public void rollback(String service, String environment, String fromTag, String toTag,
                         String commit, String reason) {
        audit.warn("image-rollback actor={} service={} env={} from={} to={} commit={} reason={}",
                actor(), service, environment, fromTag, toTag, commit, reason);
    }

    public void ingressUpsert(String service, String environment, String host, String healthPath,
                              String certificateArn, String commit) {
        audit.info("ingress-upsert actor={} service={} env={} host={} healthPath={} certificateArn={} commit={}",
                actor(), service, environment, host, healthPath, certificateArn, commit);
    }

    public void ingressDeleted(String service, String environment) {
        audit.warn("ingress-deleted actor={} service={} env={}", actor(), service, environment);
    }

    public void certificateRequested(String domain, String environment, String arn, boolean route53) {
        audit.info("acm-requested actor={} domain={} env={} arn={} route53Cname={}",
                actor(), domain, environment, arn, route53);
    }

    private String actor() {
        String actor = MDC.get("actor");
        return actor != null && !actor.isBlank() ? actor : "system";
    }
}
