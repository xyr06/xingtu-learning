package com.a3.multi_agent_backend.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class ArticleAssetSchemaInitializer implements InitializingBean {

    private final JdbcTemplate jdbcTemplate;

    public ArticleAssetSchemaInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void afterPropertiesSet() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS article_asset (
                    asset_id VARCHAR(32) NOT NULL,
                    article_id VARCHAR(32) NULL,
                    image_url VARCHAR(1000) NOT NULL,
                    object_key VARCHAR(500) NULL,
                    file_name VARCHAR(255) NULL,
                    image_path VARCHAR(1000) NULL,
                    content_type VARCHAR(100) NULL,
                    caption VARCHAR(500) NULL,
                    sort_order INT NOT NULL DEFAULT 0,
                    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (asset_id),
                    KEY idx_article_asset_article (article_id, sort_order, create_time)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
    }
}
