package com.astravastra.catalog_service.util;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class IndexInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IndexInitializer.class);

    private final JdbcTemplate jdbcTemplate;

    public IndexInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private record IndexDefinition(String tableName, String indexName, String createSql) {}

    @Override
    public void run(ApplicationArguments args) {
        List<IndexDefinition> indexes = List.of(
            // Product lookup, filter, and sort indexes
            new IndexDefinition(
                "products",
                "idx_products_status_created",
                "CREATE INDEX idx_products_status_created ON products(status, created_at DESC, id DESC)"
            ),
            new IndexDefinition(
                "products",
                "idx_products_category_id",
                "CREATE INDEX idx_products_category_id ON products(category_id)"
            ),
            new IndexDefinition(
                "products",
                "idx_products_brand_id",
                "CREATE INDEX idx_products_brand_id ON products(brand_id)"
            ),
            new IndexDefinition(
                "products",
                "idx_products_gender",
                "CREATE INDEX idx_products_gender ON products(gender)"
            ),
            new IndexDefinition(
                "products",
                "idx_products_colour",
                "CREATE INDEX idx_products_colour ON products(colour)"
            ),
            new IndexDefinition(
                "products",
                "idx_products_discount",
                "CREATE INDEX idx_products_discount ON products(discount_percentage)"
            ),

            // Variant indexes
            new IndexDefinition(
                "product_variants",
                "idx_variants_prod_active_price",
                "CREATE INDEX idx_variants_prod_active_price ON product_variants(product_id, is_active, offer_price, price)"
            ),
            new IndexDefinition(
                "product_variants",
                "idx_variants_prod_active_size",
                "CREATE INDEX idx_variants_prod_active_size ON product_variants(product_id, is_active, size)"
            ),

            // Image, Review, and Wishlist batch lookup indexes
            new IndexDefinition(
                "product_images",
                "idx_images_product_id",
                "CREATE INDEX idx_images_product_id ON product_images(product_id, display_order)"
            ),
            new IndexDefinition(
                "product_reviews",
                "idx_reviews_prod_approved",
                "CREATE INDEX idx_reviews_prod_approved ON product_reviews(product_id, is_approved, rating)"
            ),
            new IndexDefinition(
                "wishlist",
                "idx_wishlist_user_product",
                "CREATE INDEX idx_wishlist_user_product ON wishlist(user_id, product_id)"
            )
        );

        for (IndexDefinition index : indexes) {
            createIndexIfNotExists(index);
        }
    }

    private void createIndexIfNotExists(IndexDefinition index) {
        String checkSql = """
            SELECT COUNT(1)
            FROM INFORMATION_SCHEMA.STATISTICS
            WHERE table_schema = DATABASE()
              AND table_name = ?
              AND index_name = ?
            """;

        try {
            Integer count = jdbcTemplate.queryForObject(
                checkSql,
                Integer.class,
                index.tableName(),
                index.indexName()
            );

            if (count != null && count == 0) {
                log.info("Creating missing index '{}' on table '{}'...", index.indexName(), index.tableName());
                jdbcTemplate.execute(index.createSql());
                log.info("Successfully created index '{}'.", index.indexName());
            }
        } catch (Exception e) {
            log.error("Failed to check/create index '{}' on table '{}': {}",
                index.indexName(), index.tableName(), e.getMessage());
        }
    }
}

