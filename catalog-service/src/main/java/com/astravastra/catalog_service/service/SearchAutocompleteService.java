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

	private static final List<Integer> PRICE_BUCKETS = Arrays.asList(
			199, 200, 250, 300, 400, 500, 799, 999, 1499, 1999, 2999, 4999);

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

		// Load metadata maps (can be wrapped with @Cacheable / short TTL cache for scale)
		Map<Long, Category> categoryMap = loadCategoryMap();
		Map<String, String> colourLookup = buildExactLookupMap(suggestionRepository.findDistinctActiveColours());
		Map<String, String> sizeLookup = buildExactLookupMap(suggestionRepository.findDistinctActiveSizes());

		// Parse search intent: gender, price, colour, size, and remaining category/brand tokens
		ParsedQuery parsed = parseQuery(allTokens, colourLookup, sizeLookup, categoryMap);
		List<Long> matchedCategoryIds = findMatchingCategoryIds(parsed.itemTokens, categoryMap);

		boolean hasExplicitAttr = parsed.hasPriceIntent
				|| !parsed.matchedColours.isEmpty()
				|| parsed.hasSizeIntent
				|| !parsed.matchedSizes.isEmpty();

		// Build lower-case filter lists for JPQL queries
		List<String> colourFilterLower = toLowerList(parsed.matchedColours);
		List<String> sizeFilterLower = toLowerList(parsed.matchedSizes);

		// Clean base query sent when a suggestion is clicked (never sends "un", "under", etc.)
		String cleanBaseQuery = buildCleanBaseQuery(parsed, matchedCategoryIds, categoryMap, cleanedRaw);

		Set<String> seenLabels = new HashSet<>();

		// ---------------------------------------------------------------------
		// 1. PRICE INTENT (e.g. "tshirt un", "tshirt under 500", "red under 999")
		// ---------------------------------------------------------------------
		if (parsed.hasPriceIntent) {
			List<Long> priceCatIds = matchedCategoryIds.isEmpty() ? null : matchedCategoryIds;
			if (parsed.itemTokens.isEmpty() || priceCatIds != null) {
				addPriceSuggestions(suggestions, seenLabels, safeLimit, priceCatIds, parsed, colourFilterLower,
						sizeFilterLower, categoryMap, cleanBaseQuery);
			}
		}

		// ---------------------------------------------------------------------
		// 2. SIZE INTENT (e.g. "tshirt xl", "tshirt size", "shoes 9", "xl")
		// ---------------------------------------------------------------------
		if (suggestions.size() < safeLimit && (parsed.hasSizeIntent || !parsed.matchedSizes.isEmpty())) {
			List<Long> sizeCatIds = matchedCategoryIds.isEmpty() ? null : matchedCategoryIds;
			if (parsed.itemTokens.isEmpty() || sizeCatIds != null) {
				addSizeSuggestions(suggestions, seenLabels, safeLimit, sizeCatIds, parsed, colourFilterLower,
						sizeFilterLower, categoryMap, cleanBaseQuery);
			}
		}

		// ---------------------------------------------------------------------
		// 3. COLOUR INTENT (e.g. "red", "black tshirt", "navy blue shirt")
		//    Reserve up to 4 slots for brand matches when query is colour-only
		//    (so "red" shows both "Red T-Shirts Women" and "Red Tape").
		// ---------------------------------------------------------------------
		List<SearchSuggestionItem> overflowColourSuggestions = new ArrayList<>();
		if (suggestions.size() < safeLimit && !parsed.matchedColours.isEmpty()) {
			List<Long> colourCatIds = matchedCategoryIds.isEmpty() ? null : matchedCategoryIds;
			if (parsed.itemTokens.isEmpty() || colourCatIds != null) {
				int colourSoftCap = parsed.itemTokens.isEmpty() ? Math.max(safeLimit - 4, 1) : safeLimit;
				addColourSuggestions(suggestions, overflowColourSuggestions, seenLabels, colourSoftCap, safeLimit,
						colourCatIds, parsed, colourFilterLower, sizeFilterLower, categoryMap, cleanBaseQuery);
			}
		}

		// ---------------------------------------------------------------------
		// 4. CATEGORY-DRIVEN SUGGESTIONS (e.g. "tshirt", "men tshirt")
		// ---------------------------------------------------------------------
		if (suggestions.size() < safeLimit && !hasExplicitAttr && !matchedCategoryIds.isEmpty()) {
			String baseLabel = resolveBaseCategoryLabel(matchedCategoryIds, categoryMap);

			List<Object[]> genderRows = suggestionRepository.findCategoryGenderCounts(matchedCategoryIds,
					parsed.genderFilter, colourFilterLower, sizeFilterLower, parsed.explicitMaxPrice, 4);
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
				item.setQuery(catLabel);
				item.setType("CATEGORY_GENDER");
				item.setCategoryId(catId);
				item.setGender(gender);
				addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
			}

			if (parsed.genderFilter == null) {
				SearchSuggestionItem baseItem = new SearchSuggestionItem();
				baseItem.setLabel(baseLabel);
				baseItem.setQuery(cleanBaseQuery);
				baseItem.setType("CATEGORY");
				baseItem.setCategoryId(matchedCategoryIds.size() == 1 ? matchedCategoryIds.get(0) : null);
				addUniqueSuggestion(suggestions, seenLabels, baseItem, safeLimit);
			}

			List<Object[]> brandRows = suggestionRepository.findCategoryGenderBrandCounts(matchedCategoryIds,
					parsed.genderFilter, colourFilterLower, sizeFilterLower, parsed.explicitMaxPrice, 4);
			for (Object[] row : brandRows) {
				Long catId = ((Number) row[0]).longValue();
				String gender = (String) row[1];
				String brandName = (String) row[2];
				Category cat = categoryMap.get(catId);
				if (cat == null || brandName == null || brandName.isBlank()) {
					continue;
				}
				String catLabel = cleanCategoryLabel(cat);
				String label = (gender != null && !gender.isBlank())
						? catLabel + " " + gender + " " + brandName
						: catLabel + " " + brandName;

				SearchSuggestionItem item = new SearchSuggestionItem();
				item.setLabel(label);
				item.setQuery(catLabel);
				item.setType("CATEGORY_BRAND");
				item.setCategoryId(catId);
				item.setGender(gender);
				item.setBrand(brandName);
				addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
			}

			// Mix in top colour suggestions for standard category queries (e.g. "Black T-Shirts")
			List<Object[]> colourRows = suggestionRepository.findColourCategoryGenderCounts(matchedCategoryIds,
					parsed.genderFilter, null, null, null, 2);
			for (Object[] row : colourRows) {
				Long catId = ((Number) row[0]).longValue();
				String gender = (String) row[1];
				String colour = (String) row[2];
				Category cat = categoryMap.get(catId);
				if (cat == null || colour == null || colour.isBlank()) {
					continue;
				}
				String catLabel = cleanCategoryLabel(cat);
				SearchSuggestionItem item = new SearchSuggestionItem();
				item.setLabel(colour + " " + catLabel + (gender != null && !gender.isBlank() ? " " + gender : ""));
				item.setQuery(catLabel);
				item.setType("CATEGORY_COLOR");
				item.setCategoryId(catId);
				item.setGender(gender);
				item.setColour(colour);
				addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
			}

			// Mix in 1 top price bucket for standard category queries (e.g. "T-Shirts Under 500 Men")
			addPriceSuggestions(suggestions, seenLabels, safeLimit, matchedCategoryIds, parsed, null, null,
					categoryMap, cleanBaseQuery, 2);
		}

		// ---------------------------------------------------------------------
		// 5. BRAND-DRIVEN SUGGESTIONS (e.g. "puma", "red tape", "red" -> "Red Tape")
		// ---------------------------------------------------------------------
		if (suggestions.size() < safeLimit) {
			String brandSearchTerm = buildBrandSearchTerm(cleanedRaw, parsed);
			if (brandSearchTerm != null && brandSearchTerm.length() >= 2) {
				List<Object[]> brandRows = suggestionRepository.findBrandCategorySuggestions(
						"%" + brandSearchTerm.toLowerCase() + "%",
						parsed.genderFilter, sizeFilterLower, parsed.explicitMaxPrice, 6);

				String addedExactBrand = null;
				for (Object[] row : brandRows) {
					String brandName = (String) row[0];
					Long catId = row[1] != null ? ((Number) row[1]).longValue() : null;
					String gender = (String) row[2];

					if (addedExactBrand == null && brandName != null) {
						addedExactBrand = brandName;
						SearchSuggestionItem brandOnly = new SearchSuggestionItem();
						brandOnly.setLabel(brandName);
						brandOnly.setQuery(brandName);
						brandOnly.setType("BRAND");
						brandOnly.setBrand(brandName);
						brandOnly.setSize(parsed.matchedSizes.size() == 1 ? parsed.matchedSizes.get(0) : null);
						brandOnly.setMaxPrice(parsed.explicitMaxPrice);
						addUniqueSuggestion(suggestions, seenLabels, brandOnly, safeLimit);
					}

					if (catId != null && categoryMap.containsKey(catId)) {
						String catLabel = cleanCategoryLabel(categoryMap.get(catId));
						String label = brandName + " " + catLabel;
						if (gender != null && !gender.isBlank()) {
							label = label + " " + gender;
						}
						if (parsed.explicitMaxPrice != null) {
							label = label + " Under " + parsed.explicitMaxPrice.intValue();
						}

						SearchSuggestionItem item = new SearchSuggestionItem();
						item.setLabel(label);
						item.setQuery(brandName);
						item.setType("CATEGORY_BRAND");
						item.setCategoryId(catId);
						item.setGender(gender);
						item.setBrand(brandName);
						item.setSize(parsed.matchedSizes.size() == 1 ? parsed.matchedSizes.get(0) : null);
						item.setMaxPrice(parsed.explicitMaxPrice);
						addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
					}
				}
			}
		}

		// Fill remaining slots from held-back colour suggestions (if fewer brand matches existed)
		for (int i = 0; i < overflowColourSuggestions.size() && suggestions.size() < safeLimit; i++) {
			addUniqueSuggestion(suggestions, seenLabels, overflowColourSuggestions.get(i), safeLimit);
		}

		return response;
	}

	private void addPriceSuggestions(List<SearchSuggestionItem> suggestions, Set<String> seenLabels, int safeLimit,
			List<Long> categoryIds, ParsedQuery parsed, List<String> colourFilterLower, List<String> sizeFilterLower,
			Map<Long, Category> categoryMap, String cleanBaseQuery) {
		addPriceSuggestions(suggestions, seenLabels, safeLimit, categoryIds, parsed, colourFilterLower, sizeFilterLower,
				categoryMap, cleanBaseQuery, safeLimit);
	}

	private void addPriceSuggestions(List<SearchSuggestionItem> suggestions, Set<String> seenLabels, int safeLimit,
			List<Long> categoryIds, ParsedQuery parsed, List<String> colourFilterLower, List<String> sizeFilterLower,
			Map<Long, Category> categoryMap, String cleanBaseQuery, int maxToAdd) {

		List<Object[]> rows = suggestionRepository.findPriceSuggestionRows(categoryIds, parsed.genderFilter,
				colourFilterLower, sizeFilterLower, parsed.explicitMaxPrice, 6);

		if (rows == null || rows.isEmpty()) {
			return;
		}

		String primaryColour = parsed.matchedColours.size() == 1 ? parsed.matchedColours.get(0) : null;
		String primarySize = parsed.matchedSizes.size() == 1 ? parsed.matchedSizes.get(0) : null;

		int added = 0;

		// If user entered an explicit ceiling (e.g. "tshirt under 400"), emit that exact price first
		if (parsed.explicitMaxPrice != null) {
			int exactCap = parsed.explicitMaxPrice.intValue();
			for (Object[] row : rows) {
				if (suggestions.size() >= safeLimit || added >= maxToAdd) {
					return;
				}
				Long catId = ((Number) row[0]).longValue();
				String gender = (String) row[1];
				Double minPrice = row[2] != null ? ((Number) row[2]).doubleValue() : null;
				Category cat = categoryMap.get(catId);
				if (cat == null || minPrice == null || minPrice > exactCap) {
					continue;
				}

				String catLabel = cleanCategoryLabel(cat);
				SearchSuggestionItem item = buildPriceItem(catId, catLabel, gender, primaryColour, primarySize,
						exactCap, cleanBaseQuery);
				if (addUniqueSuggestion(suggestions, seenLabels, item, safeLimit)) {
					added++;
				}
			}
		}

		// Interleave standard buckets >= each category+gender minimum active offerPrice
		for (int b = 0; b < PRICE_BUCKETS.size(); b++) {
			int bucket = PRICE_BUCKETS.get(b);
			if (parsed.explicitMaxPrice != null && bucket >= parsed.explicitMaxPrice.intValue()) {
				break;
			}
			for (Object[] row : rows) {
				if (suggestions.size() >= safeLimit || added >= maxToAdd) {
					return;
				}
				Long catId = ((Number) row[0]).longValue();
				String gender = (String) row[1];
				Double minPrice = row[2] != null ? ((Number) row[2]).doubleValue() : null;
				Category cat = categoryMap.get(catId);
				if (cat == null || minPrice == null || minPrice > bucket) {
					continue;
				}

				String catLabel = cleanCategoryLabel(cat);
				SearchSuggestionItem item = buildPriceItem(catId, catLabel, gender, primaryColour, primarySize,
						bucket, cleanBaseQuery);
				if (addUniqueSuggestion(suggestions, seenLabels, item, safeLimit)) {
					added++;
				}
			}
		}
	}

	private SearchSuggestionItem buildPriceItem(Long catId, String catLabel, String gender, String colour, String size,
			int bucket, String cleanBaseQuery) {
		StringBuilder label = new StringBuilder();
		if (colour != null) {
			label.append(colour).append(" ");
		}
		label.append(catLabel);
		if (size != null) {
			label.append(" Size ").append(size);
		}
		label.append(" Under ").append(bucket);
		if (gender != null && !gender.isBlank()) {
			label.append(" ").append(toTitleCase(gender));
		}

		SearchSuggestionItem item = new SearchSuggestionItem();
		item.setLabel(label.toString());
		item.setQuery(catLabel != null && !catLabel.isBlank() ? catLabel : cleanBaseQuery);
		item.setType("CATEGORY_PRICE");
		item.setCategoryId(catId);
		item.setGender(gender);
		item.setColour(colour);
		item.setSize(size);
		item.setMaxPrice((double) bucket);
		return item;
	}

	private void addSizeSuggestions(List<SearchSuggestionItem> suggestions, Set<String> seenLabels, int safeLimit,
			List<Long> categoryIds, ParsedQuery parsed, List<String> colourFilterLower, List<String> sizeFilterLower,
			Map<Long, Category> categoryMap, String cleanBaseQuery) {

		List<Object[]> sizeRows = suggestionRepository.findSizeCategoryGenderCounts(categoryIds, parsed.genderFilter,
				colourFilterLower, sizeFilterLower, parsed.explicitMaxPrice, safeLimit);

		String primaryColour = parsed.matchedColours.size() == 1 ? parsed.matchedColours.get(0) : null;

		for (Object[] row : sizeRows) {
			if (suggestions.size() >= safeLimit) {
				break;
			}
			Long catId = ((Number) row[0]).longValue();
			String gender = (String) row[1];
			String sizeVal = (String) row[2];
			Category cat = categoryMap.get(catId);
			if (cat == null || sizeVal == null || sizeVal.isBlank()) {
				continue;
			}

			String catLabel = cleanCategoryLabel(cat);
			StringBuilder label = new StringBuilder();
			if (primaryColour != null) {
				label.append(primaryColour).append(" ");
			}
			label.append(catLabel);
			if (gender != null && !gender.isBlank()) {
				label.append(" ").append(toTitleCase(gender));
			}
			label.append(" Size ").append(sizeVal);
			if (parsed.explicitMaxPrice != null) {
				label.append(" Under ").append(parsed.explicitMaxPrice.intValue());
			}

			SearchSuggestionItem item = new SearchSuggestionItem();
			item.setLabel(label.toString());
			item.setQuery(catLabel != null && !catLabel.isBlank() ? catLabel : cleanBaseQuery);
			item.setType("CATEGORY_SIZE");
			item.setCategoryId(catId);
			item.setGender(gender);
			item.setColour(primaryColour);
			item.setSize(sizeVal);
			item.setMaxPrice(parsed.explicitMaxPrice);
			addUniqueSuggestion(suggestions, seenLabels, item, safeLimit);
		}
	}

	private void addColourSuggestions(List<SearchSuggestionItem> suggestions,
			List<SearchSuggestionItem> overflowList, Set<String> seenLabels, int softCap, int hardCap,
			List<Long> categoryIds, ParsedQuery parsed, List<String> colourFilterLower, List<String> sizeFilterLower,
			Map<Long, Category> categoryMap, String cleanBaseQuery) {

		String primarySize = parsed.matchedSizes.size() == 1 ? parsed.matchedSizes.get(0) : null;

		List<Object[]> colourCatRows = suggestionRepository.findColourCategoryGenderCounts(categoryIds,
				parsed.genderFilter, colourFilterLower, sizeFilterLower, parsed.explicitMaxPrice, hardCap);

		for (Object[] row : colourCatRows) {
			Long catId = ((Number) row[0]).longValue();
			String gender = (String) row[1];
			String colour = (String) row[2];
			Category cat = categoryMap.get(catId);
			if (cat == null || colour == null || colour.isBlank()) {
				continue;
			}
			String catLabel = cleanCategoryLabel(cat);
			StringBuilder label = new StringBuilder();
			label.append(colour).append(" ").append(catLabel);
			if (gender != null && !gender.isBlank()) {
				label.append(" ").append(toTitleCase(gender));
			}
			if (primarySize != null) {
				label.append(" Size ").append(primarySize);
			}
			if (parsed.explicitMaxPrice != null) {
				label.append(" Under ").append(parsed.explicitMaxPrice.intValue());
			}

			SearchSuggestionItem item = new SearchSuggestionItem();
			item.setLabel(label.toString());
			item.setQuery(catLabel != null && !catLabel.isBlank() ? catLabel : cleanBaseQuery);
			item.setType("CATEGORY_COLOR");
			item.setCategoryId(catId);
			item.setGender(gender);
			item.setColour(colour);
			item.setSize(primarySize);
			item.setMaxPrice(parsed.explicitMaxPrice);

			if (suggestions.size() < softCap) {
				addUniqueSuggestion(suggestions, seenLabels, item, softCap);
			} else {
				overflowList.add(item);
			}
		}

		// Add top Colour + Category + Gender + Brand suggestions (e.g. "Red T-Shirts Women H&M")
		List<Object[]> colourBrandRows = suggestionRepository.findColourCategoryGenderBrandCounts(categoryIds,
				parsed.genderFilter, colourFilterLower, sizeFilterLower, parsed.explicitMaxPrice, 4);

		for (Object[] row : colourBrandRows) {
			Long catId = ((Number) row[0]).longValue();
			String gender = (String) row[1];
			String colour = (String) row[2];
			String brandName = (String) row[3];
			Category cat = categoryMap.get(catId);
			if (cat == null || colour == null || brandName == null) {
				continue;
			}
			String catLabel = cleanCategoryLabel(cat);
			StringBuilder label = new StringBuilder();
			label.append(colour).append(" ").append(catLabel);
			if (gender != null && !gender.isBlank()) {
				label.append(" ").append(toTitleCase(gender));
			}
			label.append(" ").append(brandName);

			SearchSuggestionItem item = new SearchSuggestionItem();
			item.setLabel(label.toString());
			item.setQuery(catLabel);
			item.setType("CATEGORY_COLOR_BRAND");
			item.setCategoryId(catId);
			item.setGender(gender);
			item.setColour(colour);
			item.setBrand(brandName);
			item.setSize(primarySize);
			item.setMaxPrice(parsed.explicitMaxPrice);

			if (suggestions.size() < softCap) {
				addUniqueSuggestion(suggestions, seenLabels, item, softCap);
			} else {
				overflowList.add(item);
			}
		}
	}

	private ParsedQuery parseQuery(List<String> tokens, Map<String, String> colourLookup,
			Map<String, String> sizeLookup, Map<Long, Category> categoryMap) {

		ParsedQuery parsed = new ParsedQuery();
		boolean prevWasPriceKeyword = false;

		int i = 0;
		while (i < tokens.size()) {
			String token = tokens.get(i);
			boolean isLast = (i == tokens.size() - 1);

			// Skip connector/noise words
			if ("for".equals(token) || "in".equals(token) || "of".equals(token) || "with".equals(token)
					|| "colour".equals(token) || "color".equals(token) || "than".equals(token)) {
				i++;
				continue;
			}

			// 1. Price keywords & partial prefixes (e.g. "under", "below", "upto", trailing "un")
			if (isPriceKeyword(token, isLast, tokens.size())) {
				parsed.hasPriceIntent = true;
				prevWasPriceKeyword = true;
				i++;
				continue;
			}

			// 2. Size keywords (e.g. "size", "sizes", trailing "siz")
			if ("size".equals(token) || "sizes".equals(token)
					|| (isLast && tokens.size() > 1 && "siz".equals(token))) {
				parsed.hasSizeIntent = true;
				prevWasPriceKeyword = false;
				i++;
				continue;
			}

			// 3. Numeric token -> price ceiling (>= 100 or after "under") vs numeric size (e.g. "9", "32")
			Integer numericVal = parsePositiveInt(token);
			if (numericVal != null) {
				if (prevWasPriceKeyword || numericVal >= 100) {
					parsed.hasPriceIntent = true;
					parsed.explicitMaxPrice = numericVal.doubleValue();
					prevWasPriceKeyword = false;
					i++;
					continue;
				}
				if (sizeLookup.containsKey(token)) {
					parsed.hasSizeIntent = true;
					addUniqueString(parsed.matchedSizes, sizeLookup.get(token));
					prevWasPriceKeyword = false;
					i++;
					continue;
				}
			}
			prevWasPriceKeyword = false;

			// 4. Gender token
			String mappedGender = mapGenderToken(token);
			if (mappedGender != null && parsed.genderFilter == null) {
				parsed.genderFilter = mappedGender;
				i++;
				continue;
			}

			// 5. Two-word exact colour match (e.g. "navy blue", "off white")
			if (i + 1 < tokens.size()) {
				String twoWord = token + " " + tokens.get(i + 1);
				if (colourLookup.containsKey(twoWord)) {
					addUniqueString(parsed.matchedColours, colourLookup.get(twoWord));
					i += 2;
					continue;
				}
			}

			// 6. One-word exact colour match (e.g. "red", "black", "yellow")
			if (colourLookup.containsKey(token)) {
				addUniqueString(parsed.matchedColours, colourLookup.get(token));
				i++;
				continue;
			}

			// 7. Exact size match from active variants (e.g. "xl", "xxl", "m", "l", "xs")
			if (sizeLookup.containsKey(token)) {
				parsed.hasSizeIntent = true;
				addUniqueString(parsed.matchedSizes, sizeLookup.get(token));
				i++;
				continue;
			}

			// 8. Partial trailing colour prefix (e.g. "bla" -> "Black") only if it doesn't match a category
			if (isLast && token.length() >= 3) {
				List<Long> catHits = findMatchingCategoryIds(Arrays.asList(token), categoryMap);
				if (catHits.isEmpty()) {
					List<String> prefixColours = findPrefixMatches(token, colourLookup, 3);
					if (!prefixColours.isEmpty()) {
						for (String c : prefixColours) {
							addUniqueString(parsed.matchedColours, c);
						}
						i++;
						continue;
					}
				}
			}

			// 9. Remaining token is treated as category/brand keyword
			parsed.itemTokens.add(token);
			i++;
		}

		return parsed;
	}

	private boolean isPriceKeyword(String token, boolean isLast, int totalTokens) {
		if ("under".equals(token) || "below".equals(token) || "upto".equals(token)
				|| "within".equals(token) || "less".equals(token) || "rs".equals(token) || "inr".equals(token)) {
			return true;
		}
		if (isLast && totalTokens > 1) {
			return "un".equals(token) || "und".equals(token) || "unde".equals(token)
					|| "belo".equals(token) || "upt".equals(token) || "withi".equals(token);
		}
		return false;
	}

	private Integer parsePositiveInt(String token) {
		if (token == null || token.isEmpty()) {
			return null;
		}
		for (int i = 0; i < token.length(); i++) {
			if (!Character.isDigit(token.charAt(i))) {
				return null;
			}
		}
		try {
			int value = Integer.parseInt(token);
			return value > 0 ? value : null;
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private Map<String, String> buildExactLookupMap(List<String> values) {
		Map<String, String> map = new HashMap<>();
		if (values == null) {
			return map;
		}
		for (String value : values) {
			if (value != null && !value.isBlank()) {
				String key = value.trim().toLowerCase();
				if (!map.containsKey(key)) {
					map.put(key, value.trim());
				}
			}
		}
		return map;
	}

	private List<String> findPrefixMatches(String prefix, Map<String, String> lookup, int maxCount) {
		List<String> matches = new ArrayList<>();
		for (Map.Entry<String, String> entry : lookup.entrySet()) {
			if (entry.getKey().startsWith(prefix)) {
				matches.add(entry.getValue());
				if (matches.size() >= maxCount) {
					break;
				}
			}
		}
		return matches;
	}

	private String buildCleanBaseQuery(ParsedQuery parsed, List<Long> matchedCategoryIds,
			Map<Long, Category> categoryMap, String cleanedRaw) {
		if (!matchedCategoryIds.isEmpty()) {
			String catLabel = resolveBaseCategoryLabel(matchedCategoryIds, categoryMap);
			if (!catLabel.isBlank()) {
				return catLabel;
			}
		}
		if (!parsed.itemTokens.isEmpty()) {
			return String.join(" ", parsed.itemTokens);
		}
		if (!parsed.matchedColours.isEmpty()) {
			return parsed.matchedColours.get(0);
		}
		return cleanedRaw;
	}

	private String buildBrandSearchTerm(String cleanedRaw, ParsedQuery parsed) {
		if (!parsed.itemTokens.isEmpty() && !parsed.matchedColours.isEmpty()) {
			// Handles brand names starting with a colour word (e.g. "Red Tape" -> "red tape")
			return cleanedRaw;
		}
		if (!parsed.itemTokens.isEmpty()) {
			return String.join(" ", parsed.itemTokens);
		}
		if (!parsed.matchedColours.isEmpty()) {
			// Allows "red" to also match brands like "Red Tape"
			return parsed.matchedColours.get(0);
		}
		return null;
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
		if (itemTokens == null || itemTokens.isEmpty()) {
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

	private List<String> toLowerList(List<String> values) {
		List<String> result = new ArrayList<>();
		for (String v : values) {
			if (v != null && !v.isBlank()) {
				result.add(v.toLowerCase());
			}
		}
		return result;
	}

	private void addUniqueString(List<String> list, String value) {
		if (value != null && !value.isBlank() && !list.contains(value)) {
			list.add(value);
		}
	}

	private String toTitleCase(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		return Character.toUpperCase(value.charAt(0)) + value.substring(1).toLowerCase();
	}

	private boolean addUniqueSuggestion(List<SearchSuggestionItem> list, Set<String> seenLabels,
			SearchSuggestionItem item, int limit) {
		if (list.size() >= limit || item.getLabel() == null || item.getLabel().isBlank()) {
			return false;
		}
		String key = item.getLabel().trim().toLowerCase();
		if (seenLabels.add(key)) {
			list.add(item);
			return true;
		}
		return false;
	}

	private static class ParsedQuery {
		String genderFilter;
		boolean hasPriceIntent;
		Double explicitMaxPrice;
		boolean hasSizeIntent;
		List<String> matchedColours = new ArrayList<>();
		List<String> matchedSizes = new ArrayList<>();
		List<String> itemTokens = new ArrayList<>();
	}
}
