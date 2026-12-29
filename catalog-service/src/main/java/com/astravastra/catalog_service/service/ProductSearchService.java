package com.astravastra.catalog_service.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.astravastra.catalog_service.dto.BreadcrumbResponse;
import com.astravastra.catalog_service.dto.CategoryFilter;
import com.astravastra.catalog_service.dto.FilterOption;
import com.astravastra.catalog_service.dto.GenderFilter;
import com.astravastra.catalog_service.dto.PriceFilter;
import com.astravastra.catalog_service.dto.ProcuctFilters;
import com.astravastra.catalog_service.dto.ProductFilterRequest;
import com.astravastra.catalog_service.dto.ProductListingResponse;
import com.astravastra.catalog_service.dto.ProductMetadata;
import com.astravastra.catalog_service.dto.ProductResponse;
import com.astravastra.catalog_service.entity.Category;
import com.astravastra.catalog_service.entity.Gender;
import com.astravastra.catalog_service.entity.Product;
import com.astravastra.catalog_service.entity.ProductImage;
import com.astravastra.catalog_service.entity.ProductReview;
import com.astravastra.catalog_service.entity.ProductVariant;
import com.astravastra.catalog_service.entity.Users;
import com.astravastra.catalog_service.repository.CategoryRepository;
import com.astravastra.catalog_service.repository.GenderRepository;
import com.astravastra.catalog_service.repository.ProductRepository;
import com.astravastra.catalog_service.repository.UserRepository;
import com.astravastra.catalog_service.repository.WishlistRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

@Service
public class ProductSearchService {

	@PersistenceContext
	private EntityManager entityManager;

	private final ProductRepository productRepository;
	private final CategoryRepository categoryRepository;
	private final GenderRepository genderRepository;
	private final UserRepository userRepository;
	private final WishlistRepository wishlistRepository;

	public ProductSearchService(ProductRepository productRepository, CategoryRepository categoryRepository,
			GenderRepository genderRepository, UserRepository userRepository, WishlistRepository wishlistRepository) {
		this.productRepository = productRepository;
		this.categoryRepository = categoryRepository;
		this.genderRepository = genderRepository;
		this.userRepository = userRepository;
		this.wishlistRepository = wishlistRepository;
	}

	@Transactional(readOnly = true)
	public ProductListingResponse searchProducts(String query, int limit, int offset,
			ProductFilterRequest filterRequest, String userEmail) {

		if (filterRequest == null) {
			filterRequest = new ProductFilterRequest();
		}

		int safeLimit = limit > 0 ? limit : 20;
		int safeOffset = Math.max(offset, 0);

		if (query == null || query.isBlank()) {
			return buildEmptyResponse();
		}

		String cleanedQuery = query.replace("+", " ").trim();
		if (cleanedQuery.isEmpty()) {
			return buildEmptyResponse();
		}

		List<String> tokens = SearchTextNormalizer.tokenizeQuery(cleanedQuery);
		if (tokens.isEmpty()) {
			return buildEmptyResponse();
		}

		// 1. Load all categories once into memory (0 extra DB queries for URLs & breadcrumbs)
		Map<Long, Category> categoryMap = loadCategoryMap();

		// 2. Resolve matching category IDs per search token using normalized word-start matching
		Map<String, List<Long>> tokenCategoryIdsMap = resolveTokenCategoryIds(tokens, categoryMap);

		// 3. Fetch ONLY matching Product IDs for keyword search (1 lightweight query)
		Specification<Product> keywordSpec = ProductSearchSpecification.buildSearchSpec(tokens, tokenCategoryIdsMap,
				null);
		List<Long> keywordProductIds = findMatchingProductIds(keywordSpec);

		if (keywordProductIds.isEmpty()) {
			return buildEmptyResponse();
		}

		// 4. Determine active spec, total count, and fetch ONLY the current page (limit/offset in SQL)
		String sort = filterRequest.getSort();
		if (sort == null || sort.isBlank()) {
			sort = "whats_new";
		}

		boolean filtersActive = hasActiveFilters(filterRequest);
		Specification<Product> activeSpec = filtersActive
				? ProductSearchSpecification.buildSearchSpec(tokens, tokenCategoryIdsMap, filterRequest)
				: keywordSpec;

		long totalItems = filtersActive ? countMatchingProducts(activeSpec) : keywordProductIds.size();

		List<Product> pagedProducts = totalItems > safeOffset
				? findPagedProducts(activeSpec, sort, safeOffset, safeLimit)
				: new ArrayList<>();

		// 5. Resolve user once & batch-check wishlist for ONLY the paged products (2 queries total)
		Long userId = null;
		Set<Long> wishlistedProductIds = new HashSet<>();

		if (userEmail != null && !userEmail.isBlank()) {
			Users user = userRepository.findUserByEmail(userEmail);
			if (user != null) {
				userId = user.getId();

				if (!pagedProducts.isEmpty()) {
					List<Long> pageProductIds = new ArrayList<>();
					for (Product product : pagedProducts) {
						pageProductIds.add(product.getId());
					}

					List<Long> foundIds = wishlistRepository.findWishlistedProductIds(userId, pageProductIds);
					if (foundIds != null) {
						wishlistedProductIds.addAll(foundIds);
					}
				}
			}
		}

		// 6. Convert ONLY the paged products to ProductResponse
		List<ProductResponse> productResponses = new ArrayList<>();
		for (Product product : pagedProducts) {
			ProductResponse item = convertToProductResponse(product, filterRequest.getSizes(),
					filterRequest.getMinPrice(), filterRequest.getMaxPrice(), userId != null,
					wishlistedProductIds.contains(product.getId()), categoryMap);
			productResponses.add(item);
		}

		// 7. Build Sidebar Filters via fast SQL aggregate queries
		List<Object[]> categoryCountRows = productRepository.countCategoriesByProductIds(keywordProductIds);

		ProcuctFilters filters = new ProcuctFilters();
		filters.setGender(getGenderFilters(keywordProductIds, filterRequest));
		filters.setCategories(buildCategoryFilters(categoryCountRows, filterRequest, categoryMap));
		filters.setBrands(getBrandFilters(keywordProductIds, filterRequest));
		filters.setColors(getColorFilters(keywordProductIds, filterRequest));
		filters.setSizes(getSizeFilters(keywordProductIds, filterRequest));

		PriceFilter priceFilter = getPriceFilters(keywordProductIds, filterRequest);
		filters.setMinPrice(priceFilter.getMinPrice());
		filters.setMaxPrice(priceFilter.getMaxPrice());

		filters.setDiscountRanges(getDiscountRanges(filterRequest));

		// 8. Build Metadata & Breadcrumbs using common category ancestor + search query
		ProductMetadata metadata = new ProductMetadata();
		metadata.setTotalItems(totalItems);
		metadata.setBreadcrumb(
				buildSearchBreadcrumb(cleanedQuery, filterRequest, categoryCountRows, tokenCategoryIdsMap, categoryMap));

		// 9. Final Response
		ProductListingResponse response = new ProductListingResponse();
		response.setMetadata(metadata);
		response.setFilters(filters);
		response.setData(productResponses);
		response.setStatus(true);

		return response;
	}

	// -------------------------------------------------------------------------
	// SQL Criteria Helpers (ID-only, Count, and DB-level Paged + Sorted Fetch)
	// -------------------------------------------------------------------------

	private List<Long> findMatchingProductIds(Specification<Product> spec) {
		CriteriaBuilder cb = entityManager.getCriteriaBuilder();
		CriteriaQuery<Long> cq = cb.createQuery(Long.class);
		Root<Product> root = cq.from(Product.class);

		cq.select(root.get("id"));
		Predicate predicate = spec.toPredicate(root, cq, cb);
		if (predicate != null) {
			cq.where(predicate);
		}

		return entityManager.createQuery(cq).getResultList();
	}

	private long countMatchingProducts(Specification<Product> spec) {
		CriteriaBuilder cb = entityManager.getCriteriaBuilder();
		CriteriaQuery<Long> cq = cb.createQuery(Long.class);
		Root<Product> root = cq.from(Product.class);

		cq.select(cb.count(root));
		Predicate predicate = spec.toPredicate(root, cq, cb);
		if (predicate != null) {
			cq.where(predicate);
		}

		Long count = entityManager.createQuery(cq).getSingleResult();
		return count != null ? count : 0L;
	}

	private List<Product> findPagedProducts(Specification<Product> spec, String sortParam, int offset, int limit) {
		CriteriaBuilder cb = entityManager.getCriteriaBuilder();
		CriteriaQuery<Product> cq = cb.createQuery(Product.class);
		Root<Product> root = cq.from(Product.class);

		Predicate predicate = spec.toPredicate(root, cq, cb);
		if (predicate != null) {
			cq.where(predicate);
		}

		switch (sortParam.toLowerCase()) {
		case "discount":
			cq.orderBy(cb.desc(root.get("discountPercentage")), cb.desc(root.get("id")));
			break;
		case "price_asc":
			cq.orderBy(cb.asc(buildMinPriceSubquery(cb, cq, root)), cb.desc(root.get("id")));
			break;
		case "price_desc":
			cq.orderBy(cb.desc(buildMinPriceSubquery(cb, cq, root)), cb.desc(root.get("id")));
			break;
		case "rating":
			cq.orderBy(cb.desc(buildAvgRatingSubquery(cb, cq, root)), cb.desc(root.get("id")));
			break;
		case "popularity":
			cq.orderBy(cb.desc(buildReviewCountSubquery(cb, cq, root)), cb.desc(root.get("id")));
			break;
		default: // whats_new
			cq.orderBy(cb.desc(root.get("addedDate")), cb.desc(root.get("id")));
			break;
		}

		return entityManager.createQuery(cq).setFirstResult(offset).setMaxResults(limit).getResultList();
	}

	private Subquery<Double> buildMinPriceSubquery(CriteriaBuilder cb, CriteriaQuery<?> cq, Root<Product> root) {
		Subquery<Double> sq = cq.subquery(Double.class);
		Root<ProductVariant> vRoot = sq.from(ProductVariant.class);
		sq.select(cb.min(vRoot.get("offerPrice"))).where(cb.equal(vRoot.get("product"), root),
				cb.isTrue(vRoot.get("active")));
		return sq;
	}

	private Subquery<Double> buildAvgRatingSubquery(CriteriaBuilder cb, CriteriaQuery<?> cq, Root<Product> root) {
		Subquery<Double> sq = cq.subquery(Double.class);
		Root<ProductReview> rRoot = sq.from(ProductReview.class);
		sq.select(cb.avg(rRoot.get("rating"))).where(cb.equal(rRoot.get("product"), root),
				cb.isTrue(rRoot.get("isApproved")));
		return sq;
	}

	private Subquery<Long> buildReviewCountSubquery(CriteriaBuilder cb, CriteriaQuery<?> cq, Root<Product> root) {
		Subquery<Long> sq = cq.subquery(Long.class);
		Root<ProductReview> rRoot = sq.from(ProductReview.class);
		sq.select(cb.count(rRoot.get("id"))).where(cb.equal(rRoot.get("product"), root),
				cb.isTrue(rRoot.get("isApproved")));
		return sq;
	}

	// -------------------------------------------------------------------------
	// Aggregate Filter Builders (SQL GROUP BY instead of entity loops)
	// -------------------------------------------------------------------------

	private List<GenderFilter> getGenderFilters(List<Long> productIds, ProductFilterRequest filterRequest) {
		List<String> presentGenders = productRepository.findDistinctGendersByProductIds(productIds);
		Set<String> genderSet = new HashSet<>(presentGenders);

		List<Gender> allGenders = genderRepository.findAllGender();
		String selectedGender = filterRequest.getGender();
		List<GenderFilter> filters = new ArrayList<>();

		for (Gender g : allGenders) {
			if (g.getName() != null && genderSet.contains(g.getName().toLowerCase())) {
				GenderFilter filter = new GenderFilter();
				filter.setId(g.getId());
				filter.setName(g.getName());
				filter.setChecked(selectedGender != null && selectedGender.equalsIgnoreCase(g.getName()));
				filters.add(filter);
			}
		}
		return filters;
	}

	private List<CategoryFilter> buildCategoryFilters(List<Object[]> rows, ProductFilterRequest request,
			Map<Long, Category> categoryMap) {

		List<Long> selectedCategoryIds = request.getCategoryIds();
		List<CategoryFilter> filters = new ArrayList<>();

		if (rows == null) {
			return filters;
		}

		for (Object[] row : rows) {
			Long catId = ((Number) row[0]).longValue();
			Long count = ((Number) row[1]).longValue();

			Category category = categoryMap.get(catId);
			if (category == null) {
				continue;
			}

			CategoryFilter filter = new CategoryFilter();
			filter.setId(category.getId());
			String displayName = (category.getMenuName() != null && !category.getMenuName().isBlank())
					? category.getMenuName()
					: category.getName();
			filter.setName(displayName);
			filter.setChecked(selectedCategoryIds != null && selectedCategoryIds.contains(category.getId()));
			filter.setCount(count);
			filters.add(filter);
		}
		return filters;
	}

	private List<CategoryFilter> getBrandFilters(List<Long> productIds, ProductFilterRequest request) {
		List<Object[]> rows = productRepository.countBrandsByProductIds(productIds);
		List<String> selectedBrands = request.getBrands();
		List<CategoryFilter> filters = new ArrayList<>();

		for (Object[] row : rows) {
			Long brandId = ((Number) row[0]).longValue();
			String brandName = (String) row[1];
			Long count = ((Number) row[2]).longValue();

			CategoryFilter filter = new CategoryFilter();
			filter.setId(brandId);
			filter.setName(brandName);
			filter.setChecked(selectedBrands != null && selectedBrands.contains(brandName));
			filter.setCount(count);
			filters.add(filter);
		}
		return filters;
	}

	private List<FilterOption> getColorFilters(List<Long> productIds, ProductFilterRequest request) {
		List<Object[]> rows = productRepository.countColoursByProductIds(productIds);
		List<String> selectedColors = request.getColors();
		List<FilterOption> filters = new ArrayList<>();

		for (Object[] row : rows) {
			String colour = (String) row[0];
			Long count = ((Number) row[1]).longValue();

			FilterOption filter = new FilterOption();
			filter.setName(colour);
			filter.setChecked(selectedColors != null && selectedColors.contains(colour));
			filter.setCount(count);
			filters.add(filter);
		}
		return filters;
	}

	private List<FilterOption> getSizeFilters(List<Long> productIds, ProductFilterRequest request) {
		List<String> sizes = productRepository.findDistinctSizesByProductIds(productIds);
		List<String> selectedSizes = request.getSizes();
		List<FilterOption> filters = new ArrayList<>();

		for (String size : sizes) {
			FilterOption filter = new FilterOption();
			filter.setName(size);
			filter.setChecked(selectedSizes != null && selectedSizes.contains(size));
			filters.add(filter);
		}
		return filters;
	}

	private PriceFilter getPriceFilters(List<Long> productIds, ProductFilterRequest request) {
		PriceFilter filter = new PriceFilter();
		if (request.getMinPrice() == null && request.getMaxPrice() == null) {
			Double maxPrice = productRepository.findMaxPriceByProductIds(productIds);
			filter.setMinPrice(100.0);
			filter.setMaxPrice(maxPrice != null ? maxPrice : 0.0);
		} else {
			filter.setMinPrice(request.getMinPrice());
			filter.setMaxPrice(request.getMaxPrice());
		}
		return filter;
	}

	private List<FilterOption> getDiscountRanges(ProductFilterRequest request) {
		List<FilterOption> ranges = new ArrayList<>();
		Integer selectedDiscount = request.getDiscount();

		for (int discount = 10; discount <= 60; discount += 10) {
			FilterOption filter = new FilterOption();
			filter.setName(discount + "% and above");
			filter.setChecked(selectedDiscount != null && selectedDiscount == discount);
			ranges.add(filter);
		}
		return ranges;
	}

	// -------------------------------------------------------------------------
	// Category Map, Breadcrumbs & Product Mapping (Zero Extra DB Calls)
	// -------------------------------------------------------------------------

	private Map<Long, Category> loadCategoryMap() {
		List<Category> allCategories = categoryRepository.findAll();
		Map<Long, Category> categoryMap = new HashMap<>();
		for (Category cat : allCategories) {
			categoryMap.put(cat.getId(), cat);
		}
		return categoryMap;
	}

	private Map<String, List<Long>> resolveTokenCategoryIds(List<String> tokens, Map<Long, Category> categoryMap) {
		Map<String, List<Long>> result = new HashMap<>();
		for (String token : tokens) {
			List<Long> matchedIds = new ArrayList<>();
			for (Category cat : categoryMap.values()) {
				boolean nameMatch = SearchTextNormalizer.matchesNormalizedText(cat.getName(), token);
				boolean menuMatch = SearchTextNormalizer.matchesNormalizedText(cat.getMenuName(), token);
				if (nameMatch || menuMatch) {
					matchedIds.add(cat.getId());
				}
			}
			result.put(token, matchedIds);
		}
		return result;
	}

	private List<BreadcrumbResponse> buildSearchBreadcrumb(String cleanedQuery, ProductFilterRequest filterRequest,
			List<Object[]> categoryCountRows, Map<String, List<Long>> tokenCategoryIdsMap,
			Map<Long, Category> categoryMap) {

		List<BreadcrumbResponse> breadcrumbs = new ArrayList<>();

		// 1. Home
		BreadcrumbResponse home = new BreadcrumbResponse();
		home.setId(null);
		home.setName("Home");
		home.setSlug("/");
		breadcrumbs.add(home);

		// 2. If user clicked a single category filter in the sidebar, show its exact path
		if (filterRequest != null && filterRequest.getCategoryIds() != null
				&& filterRequest.getCategoryIds().size() == 1) {
			List<Category> selectedHierarchy = getCategoryHierarchy(filterRequest.getCategoryIds().get(0), categoryMap);
			appendCategoryHierarchy(breadcrumbs, selectedHierarchy);
			return breadcrumbs;
		}

		// 3. Collect category IDs that have matching products
		Set<Long> resultCategoryIds = new HashSet<>();
		if (categoryCountRows != null) {
			for (Object[] row : categoryCountRows) {
				if (row[0] != null) {
					resultCategoryIds.add(((Number) row[0]).longValue());
				}
			}
		}

		// Prefer categories whose names matched the search tokens
		List<Long> targetCategoryIds = new ArrayList<>();
		if (tokenCategoryIdsMap != null) {
			for (List<Long> tokenCatIds : tokenCategoryIdsMap.values()) {
				for (Long catId : tokenCatIds) {
					if (resultCategoryIds.contains(catId) && !targetCategoryIds.contains(catId)) {
						targetCategoryIds.add(catId);
					}
				}
			}
		}

		// Fall back to all matched result categories (e.g. brand or color search)
		if (targetCategoryIds.isEmpty()) {
			targetCategoryIds.addAll(resultCategoryIds);
		}

		// 4. Find Lowest Common Ancestor hierarchy (e.g. Men/Women/Boys T-Shirts -> Clothing)
		List<Category> commonHierarchy = findCommonCategoryHierarchy(targetCategoryIds, categoryMap);
		appendCategoryHierarchy(breadcrumbs, commonHierarchy);

		// 5. Append search term unless it duplicates the last category level
		if (cleanedQuery != null && !cleanedQuery.isBlank()) {
			boolean matchesLast = false;
			if (!commonHierarchy.isEmpty()) {
				Category last = commonHierarchy.get(commonHierarchy.size() - 1);
				if (SearchTextNormalizer.normalizeForWordMatch(last.getName())
						.equals(SearchTextNormalizer.normalizeForWordMatch(cleanedQuery))) {
					matchesLast = true;
				}
			}

			if (!matchesLast) {
				BreadcrumbResponse searchCrumb = new BreadcrumbResponse();
				searchCrumb.setId(null);
				searchCrumb.setName(toTitleCase(cleanedQuery));
				searchCrumb.setSlug(slugify(cleanedQuery));
				breadcrumbs.add(searchCrumb);
			}
		}

		return breadcrumbs;
	}

	private List<Category> findCommonCategoryHierarchy(List<Long> categoryIds, Map<Long, Category> categoryMap) {
		if (categoryIds == null || categoryIds.isEmpty() || categoryMap == null) {
			return new ArrayList<>();
		}

		List<Category> commonHierarchy = null;

		for (Long catId : categoryIds) {
			List<Category> currentHierarchy = getCategoryHierarchy(catId, categoryMap);
			if (currentHierarchy.isEmpty()) {
				continue;
			}

			if (commonHierarchy == null) {
				commonHierarchy = new ArrayList<>(currentHierarchy);
			} else {
				int maxIndex = Math.min(commonHierarchy.size(), currentHierarchy.size());
				int matchCount = 0;
				while (matchCount < maxIndex
						&& commonHierarchy.get(matchCount).getId().equals(currentHierarchy.get(matchCount).getId())) {
					matchCount++;
				}
				commonHierarchy = new ArrayList<>(commonHierarchy.subList(0, matchCount));
			}

			if (commonHierarchy.isEmpty()) {
				break;
			}
		}

		return commonHierarchy != null ? commonHierarchy : new ArrayList<>();
	}

	private void appendCategoryHierarchy(List<BreadcrumbResponse> breadcrumbs, List<Category> hierarchy) {
		for (Category category : hierarchy) {
			if (category == null || category.getId() == null) {
				continue;
			}
			BreadcrumbResponse crumb = new BreadcrumbResponse();
			crumb.setId(category.getId());
			crumb.setName(category.getName());
			crumb.setSlug(category.getSlug());
			breadcrumbs.add(crumb);
		}
	}

	private List<Category> getCategoryHierarchy(Long categoryId, Map<Long, Category> categoryMap) {
		List<Category> hierarchy = new ArrayList<>();
		if (categoryId == null || categoryMap == null) {
			return hierarchy;
		}

		Category current = categoryMap.get(categoryId);

		while (current != null) {
			if (current.getId() != null) {
				hierarchy.add(current);
			}
			if (current.getParentId() == null) {
				break;
			}
			current = categoryMap.get(current.getParentId());
		}

		Collections.reverse(hierarchy);
		return hierarchy;
	}

	private ProductResponse convertToProductResponse(Product product, List<String> selectedSizes, Double minPrice,
			Double maxPrice, boolean isLoggedIn, boolean isWishlisted, Map<Long, Category> categoryMap) {

		ProductResponse response = new ProductResponse();
		response.setProductId(product.getId());
		response.setName(product.getName());
		response.setProductUrl(buildProductUrl(product, categoryMap));
		response.setAddedDate(product.getAddedDate());

		if (product.getBrand() != null) {
			response.setBrand(product.getBrand().getName());
		}

		// Images
		List<String> imageUrls = new ArrayList<>();
		if (product.getImages() != null) {
			for (ProductImage image : product.getImages()) {
				if (image.getImageUrl() != null && !imageUrls.contains(image.getImageUrl())) {
					imageUrls.add(image.getImageUrl());
				}
			}
		}
		response.setImages(imageUrls);

		// Active Variants
		if (product.getVariants() != null && !product.getVariants().isEmpty()) {
			List<String> availableSizes = new ArrayList<>();
			ProductVariant lowestVariant = null;

			for (ProductVariant variant : product.getVariants()) {
				if (!Boolean.TRUE.equals(variant.getActive())) {
					continue;
				}

				String size = variant.getSize();
				if (size != null && !availableSizes.contains(size)) {
					if (selectedSizes == null || selectedSizes.isEmpty() || selectedSizes.contains(size)) {
						availableSizes.add(size);
					}
				}

				if (variant.getPrice() != null) {
					boolean withinMin = (minPrice == null || variant.getPrice() >= minPrice);
					boolean withinMax = (maxPrice == null || variant.getPrice() <= maxPrice);
					if (withinMin && withinMax) {
						if (lowestVariant == null || variant.getPrice() < lowestVariant.getPrice()) {
							lowestVariant = variant;
						}
					}
				}
			}

			response.setAvailableSizes(availableSizes);

			if (lowestVariant != null) {
				double price = lowestVariant.getPrice();
				Double offerPriceVal = lowestVariant.getOfferPrice();
				double offerPrice = offerPriceVal != null ? offerPriceVal : price;
				double discount = price > 0 ? ((price - offerPrice) / price) * 100.0 : 0.0;

				response.setPrice(price);
				response.setOfferPrice(offerPrice);
				response.setDiscount(Math.round(discount * 100.0) / 100.0);
			} else {
				response.setPrice(0.0);
				response.setOfferPrice(0.0);
				response.setDiscount(0.0);
			}
		} else {
			response.setAvailableSizes(new ArrayList<>());
			response.setPrice(0.0);
			response.setOfferPrice(0.0);
			response.setDiscount(0.0);
		}

		// Approved Reviews
		if (product.getReviews() != null && !product.getReviews().isEmpty()) {
			long ratingSum = 0;
			int approvedCount = 0;
			for (ProductReview review : product.getReviews()) {
				if (Boolean.TRUE.equals(review.getIsApproved()) && review.getRating() != null) {
					ratingSum += review.getRating();
					approvedCount++;
				}
			}
			double averageRating = approvedCount > 0 ? (double) ratingSum / approvedCount : 0.0;
			response.setRating(Math.round(averageRating * 100.0) / 100.0);
			response.setCount(approvedCount);
		}

		if (isLoggedIn) {
			response.setIsWishlist(isWishlisted);
		}

		response.setPopularityScore(null);
		return response;
	}

	private String buildProductUrl(Product product, Map<Long, Category> categoryMap) {
		List<String> pathSegments = new ArrayList<>();

		String gender = product.getGender();
		if (gender != null && !gender.isBlank()) {
			pathSegments.add(slugify(gender));
		}

		if (product.getCategoryId() != null) {
			List<Category> hierarchy = getCategoryHierarchy(product.getCategoryId(), categoryMap);
			for (Category category : hierarchy) {
				String categoryName = category.getMenuName();
				if (categoryName == null || categoryName.isBlank()) {
					categoryName = category.getName();
				}

				String slug = slugify(categoryName);
				if (slug.equals("clothing")) {
					continue;
				}

				String genderPrefix = slugify(gender) + "-";
				if (!genderPrefix.equals("-") && slug.startsWith(genderPrefix)) {
					slug = slug.substring(genderPrefix.length());
				}

				if (!slug.isBlank() && !pathSegments.contains(slug)) {
					pathSegments.add(slug);
				}
			}
		}

		pathSegments.add(slugify(product.getName()));
		pathSegments.add(String.valueOf(product.getId()));
		pathSegments.add("buy");

		return String.join("/", pathSegments);
	}

	private boolean hasActiveFilters(ProductFilterRequest req) {
		return (req.getCategoryIds() != null && !req.getCategoryIds().isEmpty())
				|| (req.getGender() != null && !req.getGender().isBlank())
				|| (req.getBrands() != null && !req.getBrands().isEmpty())
				|| (req.getColors() != null && !req.getColors().isEmpty())
				|| (req.getSizes() != null && !req.getSizes().isEmpty()) || req.getMinPrice() != null
				|| req.getMaxPrice() != null || (req.getDiscount() != null && req.getDiscount() > 0);
	}

	private String slugify(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		return value.toLowerCase().trim().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
	}

	private String toTitleCase(String input) {
		String[] words = input.trim().split("\\s+");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < words.length; i++) {
			String word = words[i];
			if (!word.isEmpty()) {
				if (sb.length() > 0) {
					sb.append(" ");
				}
				sb.append(Character.toUpperCase(word.charAt(0)));
				if (word.length() > 1) {
					sb.append(word.substring(1).toLowerCase());
				}
			}
		}
		return sb.toString();
	}

	private ProductListingResponse buildEmptyResponse() {
		List<BreadcrumbResponse> breadcrumbs = new ArrayList<>();
		BreadcrumbResponse home = new BreadcrumbResponse();
		home.setId(null);
		home.setName("Home");
		home.setSlug("/");
		breadcrumbs.add(home);

		ProductMetadata metadata = new ProductMetadata();
		metadata.setTotalItems(0L);
		metadata.setBreadcrumb(breadcrumbs);

		ProcuctFilters filters = new ProcuctFilters();
		filters.setGender(new ArrayList<>());
		filters.setCategories(new ArrayList<>());
		filters.setBrands(new ArrayList<>());
		filters.setColors(new ArrayList<>());
		filters.setSizes(new ArrayList<>());
		filters.setMinPrice(0.0);
		filters.setMaxPrice(0.0);
		filters.setDiscountRanges(new ArrayList<>());

		ProductListingResponse response = new ProductListingResponse();
		response.setMetadata(metadata);
		response.setFilters(filters);
		response.setData(new ArrayList<>());
		response.setStatus(true);
		return response;
	}
}
