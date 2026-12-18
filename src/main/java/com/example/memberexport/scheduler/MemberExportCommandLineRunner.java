package com.example.memberexport.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Component
@ConditionalOnProperty(prefix = "member-export", name = "run-once", havingValue = "true")
public class MemberExportCommandLineRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(MemberExportCommandLineRunner.class);
    private static final DateTimeFormatter FILE_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final JobOperator jobOperator;
    private final Job memberExportJob;

    public MemberExportCommandLineRunner(JobOperator jobOperator, Job memberExportJob) {
        this.jobOperator = jobOperator;
        this.memberExportJob = memberExportJob;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        JobParameters parameters = new JobParametersBuilder()
                .addString("requestedAt", Instant.now().toString())
                .addString("exportTimestamp", LocalDateTime.now().format(FILE_TIMESTAMP_FORMAT))
                .addString("trigger", "command-line")
                .toJobParameters();

        log.info("Starting on-demand member export from command line");
        JobExecution execution = jobOperator.start(memberExportJob, parameters);
        log.info("On-demand member export finished with execution id {} and status {}",
                execution.getId(), execution.getStatus());
    }
}
