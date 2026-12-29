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
	public List<Object[]> findCategoryGenderCounts(List<Long> categoryIds, String genderFilter, int maxResults) {
		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, COUNT(p.id) FROM Product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND p.categoryId IN :categoryIds ");
		jpql.append("AND p.gender IS NOT NULL AND p.gender <> '' ");
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}
		jpql.append("GROUP BY p.categoryId, p.gender ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		query.setParameter("categoryIds", categoryIds);
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findCategoryGenderBrandCounts(List<Long> categoryIds, String genderFilter, int maxResults) {
		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.gender, b.name, COUNT(p.id) FROM Product p ");
		jpql.append("JOIN p.brand b ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND p.categoryId IN :categoryIds ");
		jpql.append("AND b.name IS NOT NULL AND b.name <> '' ");
		jpql.append("AND (b.isActive IS NULL OR b.isActive = true) ");
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}
		jpql.append("GROUP BY p.categoryId, p.gender, b.name ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		query.setParameter("categoryIds", categoryIds);
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findBrandCategorySuggestions(String brandPattern, String genderFilter, int maxResults) {
		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT b.name, p.categoryId, p.gender, COUNT(p.id) FROM Product p ");
		jpql.append("JOIN p.brand b ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND LOWER(b.name) LIKE :brandPattern ");
		jpql.append("AND (b.isActive IS NULL OR b.isActive = true) ");
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}
		jpql.append("GROUP BY b.name, p.categoryId, p.gender ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		query.setParameter("brandPattern", brandPattern);
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> findCategoryColourCounts(List<Long> categoryIds, String genderFilter, int maxResults) {
		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT p.categoryId, p.colour, COUNT(p.id) FROM Product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND p.categoryId IN :categoryIds ");
		jpql.append("AND p.colour IS NOT NULL AND p.colour <> '' ");
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}
		jpql.append("GROUP BY p.categoryId, p.colour ");
		jpql.append("ORDER BY COUNT(p.id) DESC");

		Query query = entityManager.createQuery(jpql.toString());
		query.setParameter("categoryIds", categoryIds);
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}
		query.setMaxResults(maxResults);
		return query.getResultList();
	}

	public Double findMinActiveOfferPrice(List<Long> categoryIds, String genderFilter) {
		StringBuilder jpql = new StringBuilder();
		jpql.append("SELECT MIN(v.offerPrice) FROM ProductVariant v ");
		jpql.append("JOIN v.product p ");
		jpql.append("WHERE LOWER(p.status) = 'active' ");
		jpql.append("AND v.active = true ");
		jpql.append("AND v.offerPrice IS NOT NULL ");
		jpql.append("AND p.categoryId IN :categoryIds ");
		if (genderFilter != null && !genderFilter.isBlank()) {
			jpql.append("AND LOWER(p.gender) = :gender ");
		}

		Query query = entityManager.createQuery(jpql.toString());
		query.setParameter("categoryIds", categoryIds);
		if (genderFilter != null && !genderFilter.isBlank()) {
			query.setParameter("gender", genderFilter.toLowerCase());
		}

		Object result = query.getSingleResult();
		return result != null ? ((Number) result).doubleValue() : null;
	}
}

