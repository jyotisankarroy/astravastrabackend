package com.astravastra.catalog_service.service;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import com.astravastra.catalog_service.dto.ProductFilterRequest;
import com.astravastra.catalog_service.entity.Brand;
import com.astravastra.catalog_service.entity.Product;
import com.astravastra.catalog_service.entity.ProductVariant;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ProductSearchSpecification {

    public static Specification<Product> buildSearchSpec(
            List<String> tokens,
            Map<String, List<Long>> tokenCategoryIdsMap,
            ProductFilterRequest filters) {

        return (root, query, cb) -> {
            List<Predicate> andPredicates = new ArrayList<>();

            Join<Product, Brand> brandJoin = root.join("brand", JoinType.LEFT);

            // 1. Keyword Search across Product + Brand fields
            if (tokens != null && !tokens.isEmpty()) {
                for (String token : tokens) {
                    String pattern = "%" + token.toLowerCase() + "%";
                    List<Predicate> tokenOrPredicates = new ArrayList<>();

                    tokenOrPredicates.add(cb.like(cb.lower(root.get("name")), pattern));
                    tokenOrPredicates.add(cb.like(cb.lower(root.get("description")), pattern));
                    tokenOrPredicates.add(cb.like(cb.lower(root.get("shortDescription")), pattern));
                    tokenOrPredicates.add(cb.like(cb.lower(root.get("categoryName")), pattern));
                    tokenOrPredicates.add(cb.like(cb.lower(root.get("gender")), pattern));
                    tokenOrPredicates.add(cb.like(cb.lower(root.get("colour")), pattern));
                    tokenOrPredicates.add(cb.like(cb.lower(brandJoin.get("name")), pattern));

                    List<Long> matchedCategoryIds = tokenCategoryIdsMap.get(token);
                    if (matchedCategoryIds != null && !matchedCategoryIds.isEmpty()) {
                        tokenOrPredicates.add(root.get("categoryId").in(matchedCategoryIds));
                    }

                    andPredicates.add(cb.or(tokenOrPredicates.toArray(new Predicate[0])));
                }
            }

            // 2. Sidebar Filters
            if (filters != null) {
                if (filters.getCategoryIds() != null && !filters.getCategoryIds().isEmpty()) {
                    andPredicates.add(root.get("categoryId").in(filters.getCategoryIds()));
                }

                if (filters.getGender() != null && !filters.getGender().isBlank()) {
                    andPredicates.add(cb.equal(cb.lower(root.get("gender")), filters.getGender().toLowerCase()));
                }

                if (filters.getBrands() != null && !filters.getBrands().isEmpty()) {
                    andPredicates.add(brandJoin.get("name").in(filters.getBrands()));
                }

                if (filters.getColors() != null && !filters.getColors().isEmpty()) {
                    andPredicates.add(root.get("colour").in(filters.getColors()));
                }

                if (filters.getDiscount() != null && filters.getDiscount() > 0) {
                    andPredicates.add(cb.greaterThanOrEqualTo(
                            root.get("discountPercentage"), filters.getDiscount()));
                }

                // Join variants only when size or price filters are provided
                boolean needsVariantJoin = (filters.getSizes() != null && !filters.getSizes().isEmpty())
                        || filters.getMinPrice() != null
                        || filters.getMaxPrice() != null;

                if (needsVariantJoin) {
                    Join<Product, ProductVariant> variantJoin = root.join("variants", JoinType.INNER);

                    if (filters.getSizes() != null && !filters.getSizes().isEmpty()) {
                        andPredicates.add(variantJoin.get("size").in(filters.getSizes()));
                    }

                    if (filters.getMinPrice() != null) {
                        andPredicates.add(cb.greaterThanOrEqualTo(
                                variantJoin.get("price"), filters.getMinPrice()));
                    }

                    if (filters.getMaxPrice() != null) {
                        andPredicates.add(cb.lessThanOrEqualTo(
                                variantJoin.get("price"), filters.getMaxPrice()));
                    }
                }
            }

            query.distinct(true);
            return cb.and(andPredicates.toArray(new Predicate[0]));
        };
    }
}
