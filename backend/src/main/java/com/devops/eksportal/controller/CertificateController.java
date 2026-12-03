package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.AcmCertificateDto;
import com.devops.eksportal.dto.PortalDtos.AcmCertificateRequest;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.service.AwsAcmService;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.PortalDemoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AWS Certificate Manager (ACM) request / listing / DNS validation records, optionally
 * injecting the issued certificate ARN straight into the ALB ingress Helm values.
 */
@RestController
@RequestMapping("/api/certificates")
@Tag(name = "Certificates")
public class CertificateController {

    private final AwsAcmService acmService;
    private final PortalDemoService demo;
    private final HelmValuesGitOpsService gitOps;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    public CertificateController(AwsAcmService acmService, PortalDemoService demo,
                                 HelmValuesGitOpsService gitOps) {
        this.acmService = acmService;
        this.demo = demo;
        this.gitOps = gitOps;
    }

    @Operation(summary = "List ACM certificates", description = "Includes DNS validation records and ALB attachment state.")
    @GetMapping
    public List<AcmCertificateDto> list(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        return mockMode ? demo.certificatesFor(env.getSlug()) : acmService.listCertificatesForEnvironment(env.getSlug());
    }

    @Operation(summary = "Request a certificate",
        description = "Requests a DNS-validated ACM certificate, optionally creating the Route 53 CNAME and injecting the ARN into the ingress values.")
    @PostMapping
    public ResponseEntity<AcmCertificateDto> request(@Valid @RequestBody AcmCertificateRequest request) {
        EnvironmentName env = EnvironmentName.fromSlug(request.environment());
        if (mockMode) {
            return ResponseEntity.status(HttpStatus.CREATED).body(demo.requestCertificate(request));
        }
        if (request.serviceName() != null && !request.serviceName().isBlank()) {
            gitOps.requireService(request.serviceName());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(acmService.requestCertificate(request));
    }
}
