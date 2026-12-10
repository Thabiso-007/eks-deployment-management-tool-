package com.devops.eksportal.service;

import lombok.extern.slf4j.Slf4j;
import com.devops.eksportal.model.EnvironmentName;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.route53.Route53Client;
import software.amazon.awssdk.services.route53.model.*;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Creates the ACM DNS validation CNAME in Route 53 so certificate issuance is hands-free.
 */
@Slf4j
@Slf4j
@Service
public class Route53DnsService {

    private final AwsClientFactory awsClients;

    public Route53DnsService(AwsClientFactory awsClients) {
        this.awsClients = awsClients;
    }

    /**
     * Writes the ACM validation CNAME in the environment's own AWS account — the zone and the
     * certificate must live together or validation never completes.
     */
    public String upsertValidationRecord(EnvironmentName environment, String recordName, String recordValue) {
        Route53Client route53Client = awsClients.route53(environment);
        List<HostedZone> zones = route53Client.listHostedZones().hostedZones();

        String normalized = normalize(recordName);
        Optional<HostedZone> match = zones.stream()
                .filter(zone -> normalized.endsWith(normalize(zone.name())))
                .max(Comparator.comparingInt(zone -> zone.name().length()));

        if (match.isEmpty()) {
            log.warn("No Route 53 hosted zone in {} matches {} — create the ACM validation CNAME manually",
                    environment.getSlug(), recordName);
            return "NO_HOSTED_ZONE";
        }

        HostedZone zone = match.get();
        ChangeBatch batch = ChangeBatch.builder()
                .comment("ACM DNS validation for " + recordName)
                .changes(Change.builder()
                        .action(ChangeAction.UPSERT)
                        .resourceRecordSet(ResourceRecordSet.builder()
                                .name(normalized)
                                .type(RRType.CNAME)
                                .ttl(300L)
                                .resourceRecords(ResourceRecord.builder().value(normalize(recordValue)).build())
                                .build())
                        .build())
                .build();

        try {
            route53Client.changeResourceRecordSets(ChangeResourceRecordSetsRequest.builder()
                    .hostedZoneId(zone.id())
                    .changeBatch(batch)
                    .build());
            log.info("Route 53 CNAME upserted {} -> {} in zone {}", normalized, normalize(recordValue), zone.name());
            return "CREATED_IN_" + zone.name();
        } catch (Exception ex) {
            log.warn("Route 53 upsert failed for {} in zone {}: {}", recordName, zone.name(), ex.getMessage());
            return "FAILED: " + ex.getMessage();
        }
    }

    private String normalize(String dnsName) {
        if (dnsName == null) {
            return "";
        }
        String trimmed = dnsName.trim();
        return trimmed.endsWith(".") ? trimmed : trimmed + ".";
    }
}
