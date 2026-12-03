package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.AcmCertificateDto;
import com.devops.eksportal.dto.PortalDtos.AcmCertificateRequest;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.service.AwsAcmService;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.PortalDemoService;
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

    @GetMapping
    public List<AcmCertificateDto> list(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        return mockMode ? demo.certificatesFor(env.getSlug()) : acmService.listCertificatesForEnvironment(env.getSlug());
    }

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
