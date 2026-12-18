# Member Export Batch

A Spring Boot 4.0.2 / Java 25 / Spring Batch application that runs a scheduled export from PostgreSQL and writes pipe-delimited CSV files (`.csv`).

## Features

- Daily schedule configured in `application.yml`.
- Spring Batch job with JDBC paging reader.
- Reads only `id, firstname, lastname, dateofbirth, gender`.
- Uses database paging and a configurable chunk/page size to bound memory use.
- Creates a new pipe-delimited file after every configurable number of records (default 5,000).
- Output file names: `members-YYYY-MM-DD-0001.csv`, `members-YYYY-MM-DD-0002.csv`, etc.
- Spring Batch metadata tables are initialized automatically for local development.

## Requirements

- JDK 25
- Maven 3.9+
- PostgreSQL 19 (or another PostgreSQL release supported by your JDBC driver)

> PostgreSQL server version is selected independently of Spring Boot. The project uses the PostgreSQL JDBC driver managed by the Spring Boot 4.0.2 dependency BOM.

## 1. Configure database

Edit `src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/memberdb
    username: postgres
    password: change-me
```

The application expects the `member` table with lowercase PostgreSQL identifiers:

```sql
CREATE TABLE member (
    id BIGINT PRIMARY KEY,
    firstname VARCHAR(100) NOT NULL,
    lastname VARCHAR(100) NOT NULL,
    dateofbirth DATE,
    gender VARCHAR(10) CHECK (gender IN ('Male', 'Female', 'Other'))
);
```

If the table was created using unquoted `FirstName`, `LastName`, and `DateOfBirth`, PostgreSQL folds those names to lowercase, so this matches.

## 2. Configure schedule and output

```yaml
spring:
  task:
    scheduling:
      time-zone: Asia/Kolkata

member-export:
  cron: "0 0 1 * * *"
  records-per-file: 5000
  page-size: 1000
  output-directory: "./output"
```

Spring's six-field cron format is `second minute hour day-of-month month day-of-week`.
For example, `0 0 1 * * *` runs daily at 1:00 AM.

- `records-per-file`: number of member data rows per output file (header is additional).
- `page-size`: database page size and chunk commit interval. The default 1,000 divides evenly into the default 5,000 rows per file. Keep `records-per-file` a multiple of `page-size` if you need each file to contain exactly the configured number of data rows.
- `output-directory`: directory created if it does not exist.

## 3. Run

```bash
mvn clean package
mvn spring-boot:run
```

The scheduler starts automatically. To test immediately, temporarily set the cron to every minute:

```yaml
member-export:
  cron: "0 * * * * *"
```

Restore the daily cron after testing.

## 4. Example output

```text
id|firstname|lastname|dateofbirth|gender
1|Rahul|Reddy|1990-05-15|Male
2|Priya|Sharma|1992-08-20|Female
```

The date format is ISO-8601 (`yyyy-MM-dd`). Empty database dates are written as empty fields.

## Operational notes

1. The job uses an increasing `id` sort key for stable paging. `id` must be a unique, indexed key (the primary key meets this requirement).
2. The page/chunk size is set to 1,000 by default; file rollover remains 5,000 records. This means a 5,000-row file is written over multiple committed chunks.
3. Spring Batch metadata uses the same datasource by default. For production, run the Spring Batch schema migration as a controlled deployment rather than allowing automatic schema initialization; set `spring.batch.jdbc.initialize-schema: never` after provisioning metadata tables.
4. The sample is intended for one application instance. If multiple replicas run, use a distributed lock or deployment-level singleton so two schedulers do not export the same data simultaneously.
5. The output directory must be writable by the application process. For containers, mount a persistent volume or upload completed files to object storage.
6. The scheduled launch uses a unique `scheduledAt` parameter, so each daily run is a distinct Spring Batch job instance.
7. The application exports all rows present when the job pages through the table; for a consistent point-in-time snapshot under concurrent writes, use an explicit high-water-mark strategy or a database snapshot appropriate to your workload.

Commands to invoke manual extract
java -jar target/member-export-batch-1.0.0.jar --member-export.run-once=true --member-export.scheduler.enabled=false
