package com.example.memberexport.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Component
@ConditionalOnProperty(prefix = "member-export.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MemberExportScheduler {
    private static final Logger log = LoggerFactory.getLogger(MemberExportScheduler.class);

    private final JobOperator jobOperator;
    private final Job memberExportJob;
    private final JobRepository jobRepository;

    // 10-12-2026: Use JobRepository metadata queries because JobExplorer is deprecated in Spring Batch 6.
    public MemberExportScheduler(JobOperator jobOperator, Job memberExportJob, JobRepository jobRepository) {
        this.jobOperator = jobOperator;
        this.memberExportJob = memberExportJob;
        this.jobRepository = jobRepository;
    }

    @Scheduled(cron = "${member-export.cron}", zone = "${spring.task.scheduling.time-zone:Asia/Kolkata}")
    public void runDailyMemberExport() {
        try {
            List<JobInstance> instances = jobRepository.getJobInstances("memberExportJob", 0, 1);
            if (!instances.isEmpty()) {
                List<JobExecution> executions = jobRepository.getJobExecutions(instances.get(0));
                if (!executions.isEmpty()) {
                    JobExecution latest = executions.get(executions.size() - 1);
                    if (latest.getStatus().isRunning()) {
                        log.info("Member export is already running; skipping this scheduled launch");
                        return;
                    }
                    if (latest.getStatus() == BatchStatus.FAILED || latest.getStatus() == BatchStatus.STOPPED) {
                        log.info("Restarting failed member export execution {}", latest.getId());
                        jobOperator.start(memberExportJob, latest.getJobParameters());
                        return;
                    }
                }
            }

            String exportTimestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
            JobParameters parameters = new JobParametersBuilder()
                    // 10-12-2026: Stable identifying parameters let Spring Batch resume the previous failed instance.
                    .addString("scheduledAt", Instant.now().toString())
                    .addString("exportTimestamp", exportTimestamp)
                    .toJobParameters();
            log.info("Starting scheduled member export");
            jobOperator.start(memberExportJob, parameters);
        } catch (Exception exception) {
            log.error("Member export job failed to launch", exception);
        }
    }
}
