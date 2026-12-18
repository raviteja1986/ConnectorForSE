-- PostgreSQL table matching the table definition in the user's database.
-- The unquoted identifiers FirstName, LastName and DateOfBirth are stored lowercase.
CREATE TABLE IF NOT EXISTS member (
    id BIGINT PRIMARY KEY,
    firstname VARCHAR(100) NOT NULL,
    lastname VARCHAR(100) NOT NULL,
    dateofbirth DATE,
    gender VARCHAR(10) CHECK (gender IN ('Male', 'Female', 'Other'))
);

-- Spring Batch 6 metadata schema is initialized by Spring Boot using
-- spring.batch.jdbc.initialize-schema=always.
