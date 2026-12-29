package com.astravastra.catalog_service.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.jpa.domain.Specification;

import com.astravastra.catalog_service.dto.ProductFilterRequest;
import com.astravastra.catalog_service.entity.Brand;
import com.astravastra.catalog_service.entity.Product;
import com.astravastra.catalog_service.entity.ProductVariant;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;


import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;

public class ProductSearchSpecification {

	public static Specification<Product> buildSearchSpec(List<String> tokens,
			Map<String, List<Long>> tokenCategoryIdsMap, ProductFilterRequest filters) {

		return (root, query, cb) -> {
			List<Predicate> andPredicates = new ArrayList<>();

			Join<Product, Brand> brandJoin = root.join("brand", JoinType.LEFT);

			andPredicates.add(cb.equal(cb.lower(root.get("status")), "active"));

			// 1. Word-start normalized keyword search
			if (tokens != null && !tokens.isEmpty()) {
				Expression<String> normName = buildNormalizedPaddedExpression(cb, root.get("name"));
				Expression<String> normCategoryName = buildNormalizedPaddedExpression(cb, root.get("categoryName"));
				Expression<String> normGender = buildNormalizedPaddedExpression(cb, root.get("gender"));
				Expression<String> normColour = buildNormalizedPaddedExpression(cb, root.get("colour"));
				Expression<String> normBrandName = buildNormalizedPaddedExpression(cb, brandJoin.get("name"));

				for (String token : tokens) {
					List<Predicate> tokenOrPredicates = new ArrayList<>();
					List<String> patterns = SearchTextNormalizer.getSqlWordStartPatterns(token);

					for (String pattern : patterns) {
						tokenOrPredicates.add(cb.like(normName, pattern));
						tokenOrPredicates.add(cb.like(normCategoryName, pattern));
						tokenOrPredicates.add(cb.like(normGender, pattern));
						tokenOrPredicates.add(cb.like(normColour, pattern));
						tokenOrPredicates.add(cb.like(normBrandName, pattern));
					}

					List<Long> matchedCategoryIds = tokenCategoryIdsMap.get(token);
					if (matchedCategoryIds != null && !matchedCategoryIds.isEmpty()) {
						tokenOrPredicates.add(root.get("categoryId").in(matchedCategoryIds));
					}

					andPredicates.add(cb.or(tokenOrPredicates.toArray(new Predicate[0])));
				}
			}

			// 2. Product-level sidebar filters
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
					andPredicates.add(cb.greaterThanOrEqualTo(root.get("discountPercentage"), filters.getDiscount()));
				}

				// 3. Variant-level filters via EXISTS
				boolean needsVariantFilter = (filters.getSizes() != null && !filters.getSizes().isEmpty())
						|| filters.getMinPrice() != null || filters.getMaxPrice() != null;

				if (needsVariantFilter) {
					Subquery<Long> variantSubquery = query.subquery(Long.class);
					Root<ProductVariant> variantRoot = variantSubquery.from(ProductVariant.class);

					List<Predicate> variantPredicates = new ArrayList<>();
					variantPredicates.add(cb.equal(variantRoot.get("product"), root));
					variantPredicates.add(cb.isTrue(variantRoot.get("active")));

					if (filters.getSizes() != null && !filters.getSizes().isEmpty()) {
						variantPredicates.add(variantRoot.get("size").in(filters.getSizes()));
					}
					
					Expression<Double> effectivePrice = cb.coalesce(variantRoot.get("offerPrice"), variantRoot.get("price"));

					if (filters.getMinPrice() != null) {
						variantPredicates.add(cb.greaterThanOrEqualTo(effectivePrice, filters.getMinPrice()));
					}

					if (filters.getMaxPrice() != null) {
						variantPredicates.add(cb.lessThanOrEqualTo(effectivePrice, filters.getMaxPrice()));
					}

					variantSubquery.select(cb.literal(1L)).where(variantPredicates.toArray(new Predicate[0]));
					andPredicates.add(cb.exists(variantSubquery));
				}
			}

			return cb.and(andPredicates.toArray(new Predicate[0]));
		};
	}

	/**
	 * Produces: CONCAT(' ', REPLACE(REPLACE(LOWER(column), '-', ''), '''', ''), ' ')
	 */
	private static Expression<String> buildNormalizedPaddedExpression(CriteriaBuilder cb, Expression<String> column) {
		Expression<String> lower = cb.lower(column);
		Expression<String> noHyphen = cb.function("replace", String.class, lower, cb.literal("-"), cb.literal(""));
		Expression<String> noApostrophe = cb.function("replace", String.class, noHyphen, cb.literal("'"),
				cb.literal(""));
		return cb.concat(cb.concat(" ", noApostrophe), " ");
	}
}
