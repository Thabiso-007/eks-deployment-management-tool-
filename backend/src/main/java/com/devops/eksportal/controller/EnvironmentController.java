package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.EnvironmentDto;
import com.devops.eksportal.model.EnvironmentName;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/environments")
public class EnvironmentController {

    @GetMapping
    public List<EnvironmentDto> environments() {
        return Arrays.stream(EnvironmentName.values())
                .map(env -> new EnvironmentDto(
                        env.getSlug(),
                        env.getSlug().toUpperCase(),
                        env.isMockEnvironment(),
                        env.getEksCluster(),
                        env.getDefaultNamespace(),
                        env.isMockEnvironment() ? "mock" : "promotion"
                ))
                .toList();
    }
}
