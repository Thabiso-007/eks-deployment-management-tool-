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

    private final AcmClient acmClient;
    private final HelmValuesGitOpsService helmValuesGitOpsService;
    private final Route53DnsService route53DnsService;
    private final AuditLog audit;

    public AwsAcmService(AcmClient acmClient,
                         HelmValuesGitOpsService helmValuesGitOpsService,
                         Route53DnsService route53DnsService,
                         AuditLog audit) {
        this.acmClient = acmClient;
        this.helmValuesGitOpsService = helmValuesGitOpsService;
        this.route53DnsService = route53DnsService;
        this.audit = audit;
    }

    public List<AcmCertificateDto> listCertificatesForEnvironment(String envSlug) {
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
            results.add(mapToDto(cert, envSlug));
        }
        return results;
    }

    public AcmCertificateDto requestCertificate(AcmCertificateRequest request) {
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
        log.info("ACM certificate requested domain={} env={} arn={} sans={}",
                request.domainName(), request.environment(), certificateArn,
                request.subjectAlternativeNames());

        DescribeCertificateResponse detailRes = acmClient.describeCertificate(
                DescribeCertificateRequest.builder().certificateArn(certificateArn).build()
        );

        if (request.createRoute53ValidationRecords()) {
            createDnsValidationRecords(detailRes.certificate());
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

        return mapToDto(detailRes.certificate(), request.environment());
    }

    private void createDnsValidationRecords(CertificateDetail certificate) {
        if (certificate.domainValidationOptions() == null) {
            return;
        }
        for (DomainValidation validation : certificate.domainValidationOptions()) {
            ResourceRecord record = validation.resourceRecord();
            if (record == null || record.name() == null || record.value() == null) {
                continue;
            }
            try {
                String result = route53DnsService.upsertValidationRecord(record.name(), record.value());
                log.info("Route 53 validation record {} -> {}", record.name(), result);
            } catch (Exception ex) {
                log.warn("Route 53 validation record could not be created for {}: {}", record.name(), ex.getMessage());
                // Certificate issuance still works; the record can be created manually from the UI.
            }
        }
    }

    private AcmCertificateDto mapToDto(CertificateDetail cert, String envSlug) {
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
                dnsRecords
        );
    }
}
