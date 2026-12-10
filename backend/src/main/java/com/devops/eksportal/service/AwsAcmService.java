package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.AcmCertificateDto;
import com.devops.eksportal.dto.PortalDtos.AcmCertificateRequest;
import com.devops.eksportal.dto.PortalDtos.AcmDnsValidationRecord;
import com.devops.eksportal.model.EnvironmentName;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.acm.AcmClient;
import software.amazon.awssdk.services.acm.model.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Integrates with AWS Certificate Manager (ACM) using AWS SDK for Java v2
 * to request DNS-validated TLS certificates for AWS ALB Ingress Controllers on EKS.
 */
@Slf4j
@Service
public class AwsAcmService {

    private final AwsClientFactory awsClients;
    private final HelmValuesGitOpsService helmValuesGitOpsService;
    private final Route53DnsService route53DnsService;
    private final AuditLog audit;

    public AwsAcmService(AwsClientFactory awsClients,
                         HelmValuesGitOpsService helmValuesGitOpsService,
                         Route53DnsService route53DnsService,
                         AuditLog audit) {
        this.awsClients = awsClients;
        this.helmValuesGitOpsService = helmValuesGitOpsService;
        this.route53DnsService = route53DnsService;
        this.audit = audit;
    }

    /**
     * Certificates are per AWS account, so the environment decides which account is queried: dev,
     * dev-1, dev-2, dev-3, sit, uat and hotfix read the non-production account, prod reads its own.
     */
    public List<AcmCertificateDto> listCertificatesForEnvironment(String envSlug) {
        EnvironmentName environment = EnvironmentName.fromSlug(envSlug);
        AwsAccountCatalog.AwsTarget target = awsClients.target(environment);
        AcmClient acmClient = awsClients.acm(environment);
        log.info("Listing ACM certificates env={} account={} region={}",
                environment.getSlug(), target.label(), target.region());

        ListCertificatesResponse listResponse = acmClient.listCertificates(
                ListCertificatesRequest.builder()
                        .certificateStatuses(
                                CertificateStatus.ISSUED,
                                CertificateStatus.PENDING_VALIDATION,
                                CertificateStatus.EXPIRED
                        )
                        .build()
        );

        List<AcmCertificateDto> results = new ArrayList<>();
        for (CertificateSummary summary : listResponse.certificateSummaryList()) {
            DescribeCertificateResponse detailRes = acmClient.describeCertificate(
                    DescribeCertificateRequest.builder()
                            .certificateArn(summary.certificateArn())
                            .build()
            );
            CertificateDetail cert = detailRes.certificate();
            results.add(mapToDto(cert, envSlug, target.accountId()));
        }
        return results;
    }

    public AcmCertificateDto requestCertificate(AcmCertificateRequest request) {
        EnvironmentName environment = EnvironmentName.fromSlug(request.environment());
        AwsAccountCatalog.AwsTarget target = awsClients.target(environment);
        AcmClient acmClient = awsClients.acm(environment);

        RequestCertificateRequest.Builder builder = RequestCertificateRequest.builder()
                .domainName(request.domainName())
                .validationMethod(ValidationMethod.DNS)
                .idempotencyToken(UUID.nameUUIDFromBytes(
                        (request.domainName() + ":" + request.environment()).getBytes()
                ).toString().replace("-", "").substring(0, 32))
                .tags(
                        Tag.builder().key("Environment").value(request.environment()).build(),
                        Tag.builder().key("ManagedBy").value("eks-devops-portal").build(),
                        Tag.builder().key("Service").value(request.serviceName() != null ? request.serviceName() : "shared-alb").build()
                );

        if (request.subjectAlternativeNames() != null && !request.subjectAlternativeNames().isEmpty()) {
            builder.subjectAlternativeNames(request.subjectAlternativeNames());
        }

        RequestCertificateResponse response = acmClient.requestCertificate(builder.build());
        String certificateArn = response.certificateArn();
        log.info("ACM certificate requested domain={} env={} account={} region={} arn={} sans={}",
                request.domainName(), environment.getSlug(), target.label(), target.region(),
                certificateArn, request.subjectAlternativeNames());

        DescribeCertificateResponse detailRes = acmClient.describeCertificate(
                DescribeCertificateRequest.builder().certificateArn(certificateArn).build()
        );

        if (request.createRoute53ValidationRecords()) {
            createDnsValidationRecords(detailRes.certificate(), environment);
        }

        if (request.autoInjectIntoHelmValues() && request.serviceName() != null && !request.serviceName().isBlank()) {
            helmValuesGitOpsService.injectCertificateArn(
                    helmValuesGitOpsService.requireService(request.serviceName()),
                    EnvironmentName.fromSlug(request.environment()),
                    certificateArn
            );
        }

        audit.certificateRequested(request.domainName(), request.environment(), certificateArn,
                request.createRoute53ValidationRecords());

        return mapToDto(detailRes.certificate(), environment.getSlug(), target.accountId());
    }

    /**
     * The validation CNAME must live in the same account as the certificate, otherwise ACM can never
     * see it. A missing hosted zone is logged with the record so it can be created by hand.
     */
    private void createDnsValidationRecords(CertificateDetail certificate, EnvironmentName environment) {
        if (certificate.domainValidationOptions() == null) {
            return;
        }
        for (DomainValidation validation : certificate.domainValidationOptions()) {
            ResourceRecord record = validation.resourceRecord();
            if (record == null || record.name() == null || record.value() == null) {
                continue;
            }
            try {
                String result = route53DnsService.upsertValidationRecord(environment, record.name(), record.value());
                log.info("Route 53 validation record {} -> {}", record.name(), result);
            } catch (Exception ex) {
                log.warn("Route 53 validation record could not be created for {}: {}", record.name(), ex.getMessage());
                // Certificate issuance still works; the record can be created manually from the UI.
            }
        }
    }

    private AcmCertificateDto mapToDto(CertificateDetail cert, String envSlug, String awsAccountId) {
        List<AcmDnsValidationRecord> dnsRecords = new ArrayList<>();
        if (cert.domainValidationOptions() != null) {
            for (DomainValidation dv : cert.domainValidationOptions()) {
                ResourceRecord rr = dv.resourceRecord();
                dnsRecords.add(new AcmDnsValidationRecord(
                        dv.domainName(),
                        rr != null ? rr.name() : "_acme-challenge." + dv.domainName(),
                        rr != null ? rr.typeAsString() : "CNAME",
                        rr != null ? rr.value() : "pending.acm-validations.aws.",
                        dv.validationStatusAsString()
                ));
            }
        }

        String inUseAlb = (cert.inUseBy() != null && !cert.inUseBy().isEmpty())
                ? cert.inUseBy().getFirst()
                : null;

        return new AcmCertificateDto(
                cert.certificateArn(),
                cert.domainName(),
                cert.subjectAlternativeNames(),
                cert.statusAsString(),
                envSlug,
                inUseAlb,
                cert.issuedAt(),
                cert.notAfter(),
                awsAccountId,
                dnsRecords
        );
    }
}
