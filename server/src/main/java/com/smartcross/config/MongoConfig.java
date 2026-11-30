package com.smartcross.config;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.concurrent.TimeUnit;

@Configuration
public class MongoConfig {
    private static final Logger log = LoggerFactory.getLogger(MongoConfig.class);

    @Value("${spring.data.mongodb.uri:}")
    private String mongoUri;

    @Bean
    @ConditionalOnExpression("!'${spring.data.mongodb.uri:}'.isEmpty()")
    public MongoTemplate mongoTemplate() {
        try {
            log.info("Connecting to MongoDB via URI: {}", mongoUri);
            ConnectionString cs = new ConnectionString(mongoUri);
            MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(cs)
                .applyToClusterSettings(b -> b.serverSelectionTimeout(1500, TimeUnit.MILLISECONDS))
                .applyToSocketSettings(b -> b.connectTimeout(1500, TimeUnit.MILLISECONDS))
                .build();
            MongoClient mongoClient = MongoClients.create(settings);
            String dbName = "smartcross";
            if (cs.getDatabase() != null && !cs.getDatabase().isEmpty()) {
                dbName = cs.getDatabase();
            }
            return new MongoTemplate(mongoClient, dbName);
        } catch (Exception e) {
            log.warn("Failed to initialize MongoDB client: {}. Falling back to in-memory mode.", e.getMessage());
            return null;
        }
    }
}
