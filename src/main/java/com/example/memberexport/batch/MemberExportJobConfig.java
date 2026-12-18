package com.example.memberexport.batch;

import com.example.memberexport.config.ExportProperties;
import com.example.memberexport.model.Member;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.database.JdbcPagingItemReader;
import org.springframework.batch.infrastructure.item.database.Order;
import org.springframework.batch.infrastructure.item.database.support.OraclePagingQueryProvider;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemStreamException;
import org.springframework.batch.infrastructure.item.file.FlatFileItemWriter;
import org.springframework.batch.infrastructure.item.file.MultiResourceItemWriter;
import org.springframework.batch.infrastructure.item.file.builder.MultiResourceItemWriterBuilder;
import org.springframework.batch.infrastructure.item.file.transform.DelimitedLineAggregator;
import org.springframework.batch.infrastructure.item.file.transform.FieldExtractor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.WritableResource;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
public class MemberExportJobConfig {
    private static final Logger log = LoggerFactory.getLogger(MemberExportJobConfig.class);

    @Bean
    public Job memberExportJob(JobRepository jobRepository, Step memberExportStep) {
        return new JobBuilder("memberExportJob", jobRepository)
                .start(memberExportStep)
                .build();
    }

    @Bean
    public Step memberExportStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            JdbcPagingItemReader<Member> memberReader,
            ItemProcessor<Member, Member> memberTestFailureProcessor,
            MultiResourceItemWriter<Member> memberMultiFileWriter,
            ExportProperties properties
    ) {
        return new StepBuilder("memberExportStep", jobRepository)
                .<Member, Member>chunk(properties.pageSize())
                .transactionManager(transactionManager)
                .reader(memberReader)
                // 10-12-2026: Optional test hook throws transient failures while processing the configured member ID.
                .processor(memberTestFailureProcessor)
                .writer(memberMultiFileWriter)
                // 10-12-2026: Retry transient database read failures up to three times; committed chunks remain restart checkpoints.
                .faultTolerant()
                .retry(TransientDataAccessException.class)
                .retryLimit(3)
                .listener(new StepExecutionListener() {
                    @Override
                    public ExitStatus afterStep(StepExecution stepExecution) {
                        log.info("Member export step {}: wrote {} records across CSV file(s); status={}",
                                stepExecution.getStepName(),
                                stepExecution.getWriteCount(),
                                stepExecution.getStatus());
                        return null;
                    }
                })
                .build();
    }

    // 10-12-2026: Set test-failure-record=6400 and test-failure-count=1 to fail once on the 6,400th processed record.
    @Bean
    @StepScope
    public ItemProcessor<Member, Member> memberTestFailureProcessor(ExportProperties properties) {
        int[] failuresRemaining = { Math.max(0, properties.testFailureCount()) };
        int configuredFailureCount = failuresRemaining[0];
        int[] failuresThrown = { 0 };
        int[] processedRecords = { 0 };
        Long[] targetMemberId = { null };
        boolean[] recoveryLogged = { false };
        return member -> {
            Integer failureRecord = properties.testFailureRecord();
            if (targetMemberId[0] == null && failureRecord != null
                    && ++processedRecords[0] == failureRecord) {
                targetMemberId[0] = member.id();
            }
            if (targetMemberId[0] != null &&
                 targetMemberId[0].equals(member.id()) && failuresRemaining[0] > 0) {
                failuresRemaining[0]--;
                failuresThrown[0]++;
                TransientDataAccessException failure = new TransientDataAccessException(
                        "Test hook failure for member id " + member.id()) { };
                log.warn("Test hook: failure {}/{} for processed record {} (member id {})",
                        failuresThrown[0], configuredFailureCount, failureRecord, member.id(), failure);
                throw failure;
            }
            if (configuredFailureCount > 0 && targetMemberId[0] != null
                    && targetMemberId[0].equals(member.id()) && !recoveryLogged[0]) {
                recoveryLogged[0] = true;
                log.info("Retry recovered: processed record {} (member id {}) passed after {} transient failure(s)",
                        failureRecord, member.id(), failuresThrown[0]);
            }
            return member;
        };
    }
    
    
    @Bean
    public JdbcPagingItemReader<Member> memberReader(
            @Qualifier("oracleDataSource") DataSource dataSource,
            ExportProperties properties
    ) throws Exception {
        OraclePagingQueryProvider queryProvider = new OraclePagingQueryProvider();
        queryProvider.setSelectClause("id, firstname, lastname, dateofbirth, gender");
        queryProvider.setFromClause("from member");

        Map<String, Order> sortKeys = new LinkedHashMap<>();
        sortKeys.put("id", Order.ASCENDING);
        queryProvider.setSortKeys(sortKeys);

        JdbcPagingItemReader<Member> reader = new JdbcPagingItemReader<>(dataSource, queryProvider);
        reader.setName("memberPagingReader");
        reader.setPageSize(properties.pageSize());
        reader.setFetchSize(properties.pageSize());
        reader.setRowMapper((rs, rowNum) -> {
            java.sql.Date dob = rs.getDate("dateofbirth");
            return new Member(
                    rs.getLong("id"),
                    rs.getString("firstname"),
                    rs.getString("lastname"),
                    dob == null ? null : dob.toLocalDate(),
                    rs.getString("gender")
            );
        });
        reader.afterPropertiesSet();
        return reader;
    }

    @Bean
    @StepScope
    public MultiResourceItemWriter<Member> memberMultiFileWriter(
            FlatFileItemWriter<Member> memberFileDelegate,
            ExportProperties properties,
            @Value("#{jobParameters['exportTimestamp']}") String timeStamp
    ) throws Exception {
        Files.createDirectories(properties.outputDirectory());

        String prefix = "members-" + timeStamp + "-";
        
        return new MultiResourceItemWriterBuilder<Member>()
                .name("memberMultiFileWriter")
                .delegate(memberFileDelegate)
                .resource(new FileSystemResource(properties.outputDirectory().resolve(prefix).toFile()))
                .itemCountLimitPerResource(properties.recordsPerFile())
                .resourceSuffixCreator(index -> String.format("%04d.csv", index))
                .build();
    }

    @Bean
    @StepScope
    // 10-12-2026: Concrete writer logs each output file path and the number of data records written to it.
    public LoggingFlatFileItemWriter memberFileDelegate() throws Exception {
        FieldExtractor<Member> extractor = member -> new Object[] {
                member.id(),
                member.firstName(),
                member.lastName(),
                member.dateOfBirth() == null ? "" : member.dateOfBirth(),
                member.gender() == null ? "" : member.gender()
        };

        DelimitedLineAggregator<Member> aggregator = new DelimitedLineAggregator<>();
        aggregator.setDelimiter("|");
        aggregator.setFieldExtractor(extractor);

        LoggingFlatFileItemWriter writer = new LoggingFlatFileItemWriter(aggregator);
        writer.setName("memberPipeDelimitedWriter");
        writer.setHeaderCallback(out -> out.write("id|firstname|lastname|dateofbirth|gender"));
        writer.setEncoding("UTF-8");
        writer.setShouldDeleteIfExists(true);
        writer.setAppendAllowed(false);
        writer.afterPropertiesSet();
        return writer;
    }   

    // 10-12-2026: MultiResourceItemWriter changes the resource between files; count writes per active resource.
    public static class LoggingFlatFileItemWriter extends FlatFileItemWriter<Member> {
        private Resource currentResource;
        private long recordsWritten;

        public LoggingFlatFileItemWriter(DelimitedLineAggregator<Member> aggregator) {
            super(aggregator);
        }

        @Override
        public void setResource(WritableResource resource) {
            super.setResource(resource);
            this.currentResource = resource;
            this.recordsWritten = 0;
        }

        @Override
        public void write(Chunk<? extends Member> items) throws Exception {
            super.write(items);
            recordsWritten += items.size();
        }

        @Override
        public void close() throws ItemStreamException {
            super.close();
            // The multi-resource writer can point the delegate at the next resource before any records are written.
            // Only report files that actually received data; an unused next resource is not a created CSV.
            if (currentResource != null && recordsWritten > 0) {
                try {
                    log.info("Created export file '{}' at '{}' with {} record(s)",
                            currentResource.getFilename(),
                            currentResource.getFile().toPath().toAbsolutePath().normalize(),
                            recordsWritten);
                } catch (java.io.IOException exception) {
                    log.info("Created export file '{}' ({}) with {} record(s)",
                            currentResource.getFilename(), currentResource.getDescription(), recordsWritten);
                }
            }
        }
    }
}
