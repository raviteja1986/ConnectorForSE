package com.example.memberexport.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OracleDataSourceConfiguration {

    @Bean(defaultCandidate = false)
    @ConfigurationProperties("member-export.oracle")
    public DataSourceProperties oracleDataSourceProperties() {
        return new DataSourceProperties();
    }

    // Keep Oracle available by qualifier without replacing Boot's primary PostgreSQL datasource.
    @Bean(defaultCandidate = false)
    @ConfigurationProperties("member-export.oracle.hikari")
    public HikariDataSource oracleDataSource(
            @Qualifier("oracleDataSourceProperties") DataSourceProperties properties
    ) {
        return properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }
}
