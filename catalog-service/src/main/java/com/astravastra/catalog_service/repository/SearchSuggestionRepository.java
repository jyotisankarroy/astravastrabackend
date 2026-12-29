package com.astravastra.catalog_service.repository;

import java.util.List;

import org.springframework.stereotype.Repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

@Repository
public class SearchSuggestionRepository {

	@PersistenceContext
	private EntityManager entityManager;

	@SuppressWarnings("unchecked")
	public List<String> findDistinctActiveColours() {
		String jpql = "SELECT DISTINCT p.colour FROM Product p "
				+ "WHERE LOWER(p.status) = 'active' "
				+ "AND p.colour IS NOT NULL AND TRIM(p.colour) <> ''";
		return entityManager.createQuery(jpql).getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<String> findDistinctActiveSizes() {
		String jpql = "SELECT DISTINCT v.size FROM ProductVariant v "
				+ "JOIN v.product p "
				+ "WHERE LOWER(p.status) = 'active' "
				+ "AND v.active = true "
				+ "AND (v.stockQuantity IS NULL OR v.stockQuantity > 0) "
				+ "AND v.size IS NOT NULL AND TRIM(v.size) <> ''";
		return entityManager.createQuery(jpql).getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findCategoryGenderCounts(List<Long> categoryIds, String genderFilter,
			List<String> colours, List<String> sizes, Double maxPrice, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, COUNT(p.id) FROM Product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND p.gender IS NOT NULL AND TRIM(p.gender) <> '' ");
		appendProductFilters(jpql, categoryIds, genderFilter, colours);
		appendVariantExistsClause(jpql, sizes, maxPrice);
		jpql.append("GROUP BY p.categoryId, p.gender ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		bindProductFilters(query, categoryIds, genderFilter, colours);
		bindVariantExistsParams(query, sizes, maxPrice);
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findCategoryGenderBrandCounts(List<Long> categoryIds, String genderFilter,
			List<String> colours, List<String> sizes, Double maxPrice, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, b.name, COUNT(p.id) FROM Product p ");
		jpql.append("JOIN p.brand b ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND b.name IS NOT NULL AND TRIM(b.name) <> '' ");
		jpql.append("AND (b.isActive IS NULL OR b.isActive = true) ");
		appendProductFilters(jpql, categoryIds, genderFilter, colours);
		appendVariantExistsClause(jpql, sizes, maxPrice);
		jpql.append("GROUP BY p.categoryId, p.gender, b.name ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		bindProductFilters(query, categoryIds, genderFilter, colours);
		bindVariantExistsParams(query, sizes, maxPrice);
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findColourCategoryGenderCounts(List<Long> categoryIds, String genderFilter,
			List<String> colours, List<String> sizes, Double maxPrice, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, p.colour, COUNT(p.id) FROM Product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND p.colour IS NOT NULL AND TRIM(p.colour) <> '' ");
		appendProductFilters(jpql, categoryIds, genderFilter, colours);
		appendVariantExistsClause(jpql, sizes, maxPrice);
		jpql.append("GROUP BY p.categoryId, p.gender, p.colour ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		bindProductFilters(query, categoryIds, genderFilter, colours);
		bindVariantExistsParams(query, sizes, maxPrice);
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findColourCategoryGenderBrandCounts(List<Long> categoryIds, String genderFilter,
			List<String> colours, List<String> sizes, Double maxPrice, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, p.colour, b.name, COUNT(p.id) FROM Product p ");
		jpql.append("JOIN p.brand b ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND p.colour IS NOT NULL AND TRIM(p.colour) <> '' ");
		jpql.append("AND b.name IS NOT NULL AND TRIM(b.name) <> '' ");
		jpql.append("AND (b.isActive IS NULL OR b.isActive = true) ");
		appendProductFilters(jpql, categoryIds, genderFilter, colours);
		appendVariantExistsClause(jpql, sizes, maxPrice);
		jpql.append("GROUP BY p.categoryId, p.gender, p.colour, b.name ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		bindProductFilters(query, categoryIds, genderFilter, colours);
		bindVariantExistsParams(query, sizes, maxPrice);
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findSizeCategoryGenderCounts(List<Long> categoryIds, String genderFilter,
			List<String> colours, List<String> sizes, Double maxPrice, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, v.size, COUNT(DISTINCT p.id) FROM ProductVariant v ");
		jpql.append("JOIN v.product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND v.active = true ");
		jpql.append("AND (v.stockQuantity IS NULL OR v.stockQuantity > 0) ");
		jpql.append("AND v.size IS NOT NULL AND TRIM(v.size) <> '' ");
		appendProductFilters(jpql, categoryIds, genderFilter, colours);
		if (sizes != null && !sizes.isEmpty()) {
			jpql.append("AND LOWER(v.size) IN :sizes ");
		}
		if (maxPrice != null) {
			jpql.append("AND COALESCE(v.offerPrice, v.price) <= :maxPrice ");
		}
		jpql.append("GROUP BY p.categoryId, p.gender, v.size ");
		jpql.append("ORDER BY COUNT(DISTINCT p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		bindProductFilters(query, categoryIds, genderFilter, colours);
		if (sizes != null && !sizes.isEmpty()) {
			query.setParameter("sizes", sizes);
		}
		if (maxPrice != null) {
			query.setParameter("maxPrice", maxPrice);
		}
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findPriceSuggestionRows(List<Long> categoryIds, String genderFilter,
			List<String> colours, List<String> sizes, Double maxPriceLimit, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, MIN(COALESCE(v.offerPrice, v.price)), COUNT(DISTINCT p.id) ");
		jpql.append("FROM ProductVariant v JOIN v.product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND v.active = true ");
		jpql.append("AND (v.stockQuantity IS NULL OR v.stockQuantity > 0) ");
		jpql.append("AND COALESCE(v.offerPrice, v.price) IS NOT NULL ");
		appendProductFilters(jpql, categoryIds, genderFilter, colours);
		if (sizes != null && !sizes.isEmpty()) {
			jpql.append("AND LOWER(v.size) IN :sizes ");
		}
		if (maxPriceLimit != null) {
			jpql.append("AND COALESCE(v.offerPrice, v.price) <= :maxPriceLimit ");
		}
		jpql.append("GROUP BY p.categoryId, p.gender ");
		jpql.append("ORDER BY COUNT(DISTINCT p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		bindProductFilters(query, categoryIds, genderFilter, colours);
		if (sizes != null && !sizes.isEmpty()) {
			query.setParameter("sizes", sizes);
		}
		if (maxPriceLimit != null) {
			query.setParameter("maxPriceLimit", maxPriceLimit);
		}
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findBrandCategorySuggestions(String brandPattern, String genderFilter,
			List<String> sizes, Double maxPrice, int maxResults) {

		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT b.name, p.categoryId, p.gender, COUNT(p.id) FROM Product p ");
		jpql.append("JOIN p.brand b ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND LOWER(b.name) LIKE :brandPattern ");
		jpql.append("AND (b.isActive IS NULL OR b.isActive = true) ");
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}
		appendVariantExistsClause(jpql, sizes, maxPrice);
		jpql.append("GROUP BY b.name, p.categoryId, p.gender ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		query.setParameter("brandPattern", brandPattern);
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}
		bindVariantExistsParams(query, sizes, maxPrice);
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	private void appendProductFilters(StringBuilder jpql, List<Long> categoryIds, String genderFilter,
			List<String> colours) {
		if (categoryIds != null && !categoryIds.isEmpty()) {
			jpql.append("AND p.categoryId IN :categoryIds ");
		}
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}
		if (colours != null && !colours.isEmpty()) {
			jpql.append("AND LOWER(p.colour) IN :colours ");
		}
	}

	private void bindProductFilters(Query query, List<Long> categoryIds, String genderFilter, List<String> colours) {
		if (categoryIds != null && !categoryIds.isEmpty()) {
			query.setParameter("categoryIds", categoryIds);
		}
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}
		if (colours != null && !colours.isEmpty()) {
			query.setParameter("colours", colours);
		}
	}

	private void appendVariantExistsClause(StringBuilder jpql, List<String> sizes, Double maxPrice) {
		boolean hasSizes = sizes != null && !sizes.isEmpty();
		boolean hasPrice = maxPrice != null;
		if (!hasSizes && !hasPrice) {
			return;
		}
		jpql.append("AND EXISTS (SELECT pv.id FROM ProductVariant pv WHERE pv.product = p ");
		jpql.append("AND pv.active = true AND (pv.stockQuantity IS NULL OR pv.stockQuantity > 0) ");
		if (hasSizes) {
			jpql.append("AND LOWER(pv.size) IN :exSizes ");
		}
		if (hasPrice) {
			jpql.append("AND COALESCE(pv.offerPrice, pv.price) <= :exMaxPrice ");
		}
		jpql.append(") ");
	}

	private void bindVariantExistsParams(Query query, List<String> sizes, Double maxPrice) {
		if (sizes != null && !sizes.isEmpty()) {
			query.setParameter("exSizes", sizes);
		}
		if (maxPrice != null) {
			query.setParameter("exMaxPrice", maxPrice);
		}
	}
}
