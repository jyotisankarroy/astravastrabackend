package com.astravastra.catalog_service.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.astravastra.catalog_service.dto.SearchSuggestionItem;
import com.astravastra.catalog_service.dto.SearchSuggestionResponse;
import com.astravastra.catalog_service.entity.Category;
import com.astravastra.catalog_service.repository.CategoryRepository;
import com.astravastra.catalog_service.repository.SearchSuggestionRepository;

@Service
public class SearchAutocompleteService {

	private static final List<Integer> PRICE_BUCKETS = Arrays.asList(500, 1000, 1500, 2000);

	private final CategoryRepository categoryRepository;
	private final SearchSuggestionRepository suggestionRepository;

	public SearchAutocompleteService(CategoryRepository categoryRepository,
			SearchSuggestionRepository suggestionRepository) {
		this.categoryRepository = categoryRepository;
		this.suggestionRepository = suggestionRepository;
	}

	@Transactional(readOnly = true)
	public SearchSuggestionResponse getSuggestions(String rawQuery, int limit) {
		SearchSuggestionResponse response = new SearchSuggestionResponse();
		response.setStatus(true);
		response.setGroupTitle("All Others");

		List<SearchSuggestionItem> suggestions = new ArrayList<>();
		response.setSuggestions(suggestions);

		int safeLimit = limit > 0 ? Math.min(limit, 15) : 10;

		if (rawQuery == null) {
			return response;
		}

		String cleanedRaw = rawQuery.replace("+", " ").trim();
		if (cleanedRaw.length() < 2) {
			return response;
		}

		List<String> allTokens = SearchTextNormalizer.tokenizeQuery(cleanedRaw);
		if (allTokens.isEmpty()) {
			return response;
		}

		// Split gender token (e.g. "men", "women", "boys", "girls") from product tokens
		String genderFilter = null;
		List<String> itemTokens = new ArrayList<>();
		for (String token : allTokens) {
			String mappedGender = mapGenderToken(token);
			if (mappedGender != null && genderFilter == null) {
				genderFilter = mappedGender;
			} else {
				itemTokens.add(token);
			}
		}

		// Load categories (consider adding @Cacheable on a helper once traffic grows)
		Map<Long, Category> categoryMap = loadCategoryMap();
		List<Long> matchedCategoryIds = findMatchingCategoryIds(itemTokens, categoryMap);

		Set<String> seenLabels = new HashSet<>();

		// 1. Category-driven suggestions (e.g. "tshirt", "men tshirt")
		if (!matchedCategoryIds.isEmpty()) {
			String baseLabel = resolveBaseCategoryLabel(matchedCategoryIds, categoryMap);

			// 1a. Category + Gender (e.g. "T-Shirts For Men", "T-Shirts For Women")
			List<Object[]> genderRows = suggestionRepository.findCategoryGenderCounts(matchedCategoryIds, genderFilter,
					4);
			for (Object[] row : genderRows) {
				Long catId = ((Number) row[0]).longValue();
				String gender = (String) row[1];
				Category cat = categoryMap.get(catId);
				if (cat == null || gender == null || gender.isBlank()) {
					continue;
				}
				String catLabel = cleanCategoryLabel(cat);
				SearchSuggestionItem item = new SearchSuggestionItem();
				item.setLabel(catLabel + " For " + gender);
				item.setQuery(cleanedRaw);
				item.setType("CATEGORY_GENDER");
				item.setCategoryId(catId);
				item.setGender(gender);
				addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
			}

			// 1b. Base category (e.g. "T-Shirts")
			if (genderFilter == null) {
				SearchSuggestionItem baseItem = new SearchSuggestionItem();
				baseItem.setLabel(baseLabel);
				baseItem.setQuery(cleanedRaw);
				baseItem.setType("CATEGORY");
				baseItem.setCategoryId(matchedCategoryIds.size() == 1 ? matchedCategoryIds.get(0) : null);
				addUniqueSuggestion(suggestions, seenLabels, baseItem, safeLimit);
			}

			// 1c. Category + Gender + Brand (e.g. "T-Shirts Men H&M", "T-Shirts Men U.S. Polo Assn.")
			List<Object[]> brandRows = suggestionRepository.findCategoryGenderBrandCounts(matchedCategoryIds,
					genderFilter, 4);
			for (Object[] row : brandRows) {
				Long catId = ((Number) row[0]).longValue();
				String gender = (String) row[1];
				String brandName = (String) row[2];
				Category cat = categoryMap.get(catId);
				if (cat == null || brandName == null || brandName.isBlank()) {
					continue;
				}
				String catLabel = cleanCategoryLabel(cat);
				String label;
				if (gender != null && !gender.isBlank()) {
					label = catLabel + " " + gender + " " + brandName;
				} else {
					label = catLabel + " " + brandName;
				}

				SearchSuggestionItem item = new SearchSuggestionItem();
				item.setLabel(label);
				item.setQuery(cleanedRaw);
				item.setType("CATEGORY_BRAND");
				item.setCategoryId(catId);
				item.setGender(gender);
				item.setBrand(brandName);
				addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
			}

			// 1d. Category + Colour (e.g. "Red T-Shirts", "Black T-Shirts")
			List<Object[]> colourRows = suggestionRepository.findCategoryColourCounts(matchedCategoryIds, genderFilter,
					2);
			for (Object[] row : colourRows) {
				Long catId = ((Number) row[0]).longValue();
				String colour = (String) row[1];
				Category cat = categoryMap.get(catId);
				if (cat == null || colour == null || colour.isBlank()) {
					continue;
				}
				String catLabel = cleanCategoryLabel(cat);
				SearchSuggestionItem item = new SearchSuggestionItem();
				item.setLabel(colour + " " + catLabel);
				item.setQuery(cleanedRaw);
				item.setType("CATEGORY_COLOR");
				item.setCategoryId(catId);
				item.setGender(genderFilter);
				item.setColour(colour);
				addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
			}

			// 1e. Price-bucket suggestion (e.g. "T-Shirts Men Under 500")
			Double minPrice = suggestionRepository.findMinActiveOfferPrice(matchedCategoryIds, genderFilter);
			if (minPrice != null) {
				for (Integer bucket : PRICE_BUCKETS) {
					if (minPrice <= bucket) {
						String label = baseLabel;
						if (genderFilter != null && !genderFilter.isBlank()) {
							label = label + " " + toTitleCase(genderFilter);
						}
						label = label + " Under " + bucket;

						SearchSuggestionItem priceItem = new SearchSuggestionItem();
						priceItem.setLabel(label);
						priceItem.setQuery(cleanedRaw);
						priceItem.setType("CATEGORY_PRICE");
						priceItem.setGender(genderFilter);
						priceItem.setMaxPrice(bucket.doubleValue());
						addUniqueSuggestion(suggestions, seenLabels, priceItem, safeLimit);
						break;
					}
				}
			}
		}

		// 2. Brand-driven suggestions (handles brand searches like "puma", "roadster", "h&m")
		if (suggestions.size() < safeLimit) {
			String brandQueryText = cleanedRaw.toLowerCase();
			List<Object[]> brandRows = suggestionRepository.findBrandCategorySuggestions("%" + brandQueryText + "%",
					genderFilter, 6);

			String exactTopBrand = null;
			for (Object[] row : brandRows) {
				String brandName = (String) row[0];
				Long catId = row[1] != null ? ((Number) row[1]).longValue() : null;
				String gender = (String) row[2];

				if (exactTopBrand == null && brandName != null) {
					exactTopBrand = brandName;
					SearchSuggestionItem brandOnly = new SearchSuggestionItem();
					brandOnly.setLabel(brandName);
					brandOnly.setQuery(brandName);
					brandOnly.setType("BRAND");
					brandOnly.setBrand(brandName);
					addUniqueSuggestion(suggestions, seenLabels, brandOnly, safeLimit);
				}

				if (catId != null && categoryMap.containsKey(catId)) {
					String catLabel = cleanCategoryLabel(categoryMap.get(catId));
					String label = brandName + " " + catLabel;
					if (gender != null && !gender.isBlank()) {
						label = label + " For " + gender;
					}

					SearchSuggestionItem item = new SearchSuggestionItem();
					item.setLabel(label);
					item.setQuery(brandName);
					item.setType("CATEGORY_BRAND");
					item.setCategoryId(catId);
					item.setGender(gender);
					item.setBrand(brandName);
					addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
				}
			}
		}

		return response;
	}

	private Map<Long, Category> loadCategoryMap() {
		List<Category> categories = categoryRepository.findAll();
		Map<Long, Category> map = new HashMap<>();
		for (Category cat : categories) {
			if (cat.getId() != null) {
				map.put(cat.getId(), cat);
			}
		}
		return map;
	}

	private List<Long> findMatchingCategoryIds(List<String> itemTokens, Map<Long, Category> categoryMap) {
		List<Long> matchedIds = new ArrayList<>();
		if (itemTokens.isEmpty()) {
			return matchedIds;
		}

		for (Category cat : categoryMap.values()) {
			if (Boolean.FALSE.equals(cat.getIsActive())) {
				continue;
			}
			boolean allMatched = true;
			for (String token : itemTokens) {
				boolean nameMatch = SearchTextNormalizer.matchesNormalizedText(cat.getName(), token);
				boolean menuMatch = SearchTextNormalizer.matchesNormalizedText(cat.getMenuName(), token);
				if (!nameMatch && !menuMatch) {
					allMatched = false;
					break;
				}
			}
			if (allMatched) {
				matchedIds.add(cat.getId());
			}
		}
		return matchedIds;
	}

	private String resolveBaseCategoryLabel(List<Long> matchedCategoryIds, Map<Long, Category> categoryMap) {
		for (Long catId : matchedCategoryIds) {
			Category cat = categoryMap.get(catId);
			if (cat != null) {
				String cleaned = cleanCategoryLabel(cat);
				if (!cleaned.isBlank()) {
					return cleaned;
				}
			}
		}
		return "";
	}

	private String cleanCategoryLabel(Category cat) {
		String raw = (cat.getMenuName() != null && !cat.getMenuName().isBlank()) ? cat.getMenuName() : cat.getName();
		if (raw == null || raw.isBlank()) {
			return "";
		}
		// Avoid duplicates like "Men T-Shirts For Men"
		return raw.trim().replaceFirst("(?i)^(men|women|boys|girls|kids)\\s+", "");
	}

	private String mapGenderToken(String token) {
		if ("men".equals(token) || "man".equals(token)) {
			return "men";
		}
		if ("women".equals(token) || "woman".equals(token)) {
			return "women";
		}
		if ("boy".equals(token) || "boys".equals(token)) {
			return "boys";
		}
		if ("girl".equals(token) || "girls".equals(token)) {
			return "girls";
		}
		if ("kid".equals(token) || "kids".equals(token)) {
			return "kids";
		}
		return null;
	}

	private String toTitleCase(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		return Character.toUpperCase(value.charAt(0)) + value.substring(1).toLowerCase();
	}

	private void addUniqueSuggestion(List<SearchSuggestionItem> list, Set<String> seenLabels,
			SearchSuggestionItem item, int limit) {
		if (list.size() >= limit || item.getLabel() == null || item.getLabel().isBlank()) {
			return;
		}
		String key = item.getLabel().trim().toLowerCase();
		if (seenLabels.add(key)) {
			list.add(item);
		}
	}
}

