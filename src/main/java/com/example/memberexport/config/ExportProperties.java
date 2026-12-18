package com.example.memberexport.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.file.Path;

@Validated
@ConfigurationProperties(prefix = "member-export")
public record ExportProperties(
        @NotBlank String cron,
        @Min(1) int recordsPerFile,
        Path outputDirectory,
        int pageSize,
        Integer testFailureRecord,
        int testFailureCount
) {
    public ExportProperties {
        if (outputDirectory == null) outputDirectory = Path.of("output");
        if (pageSize < 1) pageSize = 1000;
        if (recordsPerFile < 1) recordsPerFile = 5000;
    }
}
