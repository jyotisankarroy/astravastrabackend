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

public class ProductSearchSpecification {

	public static Specification<Product> buildSearchSpec(List<String> tokens,
			Map<String, List<Long>> tokenCategoryIdsMap, ProductFilterRequest filters) {

		return (root, query, cb) -> {
			List<Predicate> andPredicates = new ArrayList<>();

			// ManyToOne join never multiplies rows
			Join<Product, Brand> brandJoin = root.join("brand", JoinType.LEFT);

			// Only return active child/sellable products (remove if your table does not use
			// status/parentId this way)
			andPredicates.add(cb.equal(cb.lower(root.get("status")), "active"));

			// 1. Keyword Search
			if (tokens != null && !tokens.isEmpty()) {
				for (String token : tokens) {
					String pattern = "%" + token.toLowerCase() + "%";
					List<Predicate> tokenOrPredicates = new ArrayList<>();

					tokenOrPredicates.add(cb.like(cb.lower(root.get("name")), pattern));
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

			// 2. Product-level Sidebar Filters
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

				// 3. Variant-level Filters via EXISTS (no row duplication, no DISTINCT needed)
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

					if (filters.getMinPrice() != null) {
						variantPredicates.add(cb.greaterThanOrEqualTo(variantRoot.get("price"), filters.getMinPrice()));
					}

					if (filters.getMaxPrice() != null) {
						variantPredicates.add(cb.lessThanOrEqualTo(variantRoot.get("price"), filters.getMaxPrice()));
					}

					variantSubquery.select(cb.literal(1L)).where(variantPredicates.toArray(new Predicate[0]));

					andPredicates.add(cb.exists(variantSubquery));
				}
			}

			return cb.and(andPredicates.toArray(new Predicate[0]));
		};
	}
}
