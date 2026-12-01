package com.app.leafmeeting.configs;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration
@EnableJpaRepositories(basePackages = "com.app.leafmeeting.repositories.rdbms")
@EnableMongoRepositories(basePackages = "com.app.leafmeeting.repositories.documents")
public class PersistenceConfiguration {
}
