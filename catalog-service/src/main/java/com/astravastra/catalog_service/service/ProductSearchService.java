package com.astravastra.catalog_service.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
import com.astravastra.catalog_service.entity.Brand;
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
import com.astravastra.catalog_service.util.JwtUtil;

@Service
public class ProductSearchService {

	private final ProductRepository productRepository;
	private final CategoryRepository categoryRepository;
	private final GenderRepository genderRepository;
	private final UserRepository userRepository;
	private final WishlistRepository wishlistRepository;
	private final JwtUtil jwtUtil;

	public ProductSearchService(ProductRepository productRepository, CategoryRepository categoryRepository,
			GenderRepository genderRepository, UserRepository userRepository, WishlistRepository wishlistRepository,
			JwtUtil jwtUtil) {
		this.productRepository = productRepository;
		this.categoryRepository = categoryRepository;
		this.genderRepository = genderRepository;
		this.userRepository = userRepository;
		this.wishlistRepository = wishlistRepository;
		this.jwtUtil = jwtUtil;
	}

	@Transactional(readOnly = true)
	public ProductListingResponse searchProducts(String query, int limit, int offset,
			ProductFilterRequest filterRequest, String authHeader) {

		if (filterRequest == null) {
			filterRequest = new ProductFilterRequest();
		}

		int safeLimit = limit > 0 ? limit : 20;
		int safeOffset = Math.max(offset, 0);

		if (query == null || query.isBlank()) {
			return buildEmptyResponse("");
		}

		// Handle '+' in path variables (Spring decodes %20 in path segments, not '+')
		String cleanedQuery = query.replace("+", " ").trim();
		if (cleanedQuery.isEmpty()) {
			return buildEmptyResponse("");
		}

		List<String> tokens = Arrays.asList(cleanedQuery.split("\\s+"));

		// 1. Resolve matching category IDs for each search token
		Map<String, List<Long>> tokenCategoryIdsMap = new HashMap<>();
		for (String token : tokens) {
			List<Category> matchedCategories = categoryRepository
					.findByNameContainingIgnoreCaseOrMenuNameContainingIgnoreCase(token, token);
			List<Long> catIds = new ArrayList<>();
			for (Category cat : matchedCategories) {
				catIds.add(cat.getId());
			}
			tokenCategoryIdsMap.put(token, catIds);
		}

		// 2. Fetch keyword-only matches to build sidebar filters
		Specification<Product> keywordSpec = ProductSearchSpecification.buildSearchSpec(tokens, tokenCategoryIdsMap,
				null);
		List<Product> keywordMatchedProducts = productRepository.findAll(keywordSpec);

		// 3. Fetch filtered products (reuse keyword matches when no filters are active)
		List<Product> filteredProducts;
		if (hasActiveFilters(filterRequest)) {
			Specification<Product> filteredSpec = ProductSearchSpecification.buildSearchSpec(tokens,
					tokenCategoryIdsMap, filterRequest);
			filteredProducts = productRepository.findAll(filteredSpec);
		} else {
			filteredProducts = keywordMatchedProducts;
		}

		// 4. Resolve logged-in user once from Authorization header
//		Long userId = extractUserIdFromAuthHeader(authHeader);

		Long userId = 0l;

		// 5. Convert filtered products to ProductResponse
		List<ProductResponse> allProductResponses = new ArrayList<>();
		for (Product product : filteredProducts) {
			ProductResponse item = convertToProductResponse(product, filterRequest.getSizes(),
					filterRequest.getMinPrice(), filterRequest.getMaxPrice(), userId);
			allProductResponses.add(item);
		}

		// 6. Apply sorting (default: whats_new)
		String sort = filterRequest.getSort();
		if (sort == null || sort.isBlank()) {
			sort = "whats_new";
		}
		sortProducts(allProductResponses, sort);

		// 7. Apply limit & offset pagination
		long totalItems = allProductResponses.size();
		List<ProductResponse> pagedProducts = new ArrayList<>();
		if (safeOffset < allProductResponses.size()) {
			int toIndex = Math.min(safeOffset + safeLimit, allProductResponses.size());
			for (int i = safeOffset; i < toIndex; i++) {
				pagedProducts.add(allProductResponses.get(i));
			}
		}

		// 8. Metadata
		ProductMetadata metadata = new ProductMetadata();
		metadata.setTotalItems(totalItems);
		metadata.setBreadcrumb(buildSearchBreadcrumb(cleanedQuery));

		// 9. Filters (built from keywordMatchedProducts so unchecked options remain
		// visible)
		ProcuctFilters filters = new ProcuctFilters();
		filters.setGender(getGenderFilters(keywordMatchedProducts, filterRequest));
		filters.setCategories(getCategoryFilters(keywordMatchedProducts, filterRequest));
		filters.setBrands(getBrandFilters(keywordMatchedProducts, filterRequest));
		filters.setColors(getColorFilters(keywordMatchedProducts, filterRequest));
		filters.setSizes(getSizeFilters(keywordMatchedProducts, filterRequest));

		PriceFilter priceFilter = getPriceFilters(keywordMatchedProducts, filterRequest);
		filters.setMinPrice(priceFilter.getMinPrice());
		filters.setMaxPrice(priceFilter.getMaxPrice());

		filters.setDiscountRanges(getDiscountRanges(filterRequest));

		// 10. Final Response
		ProductListingResponse response = new ProductListingResponse();
		response.setMetadata(metadata);
		response.setFilters(filters);
		response.setData(pagedProducts);
		response.setStatus(true);

		return response;
	}

//	private Long extractUserIdFromAuthHeader(String authHeader) {
//		if (authHeader == null || !authHeader.startsWith("Bearer ")) {
//			return null;
//		}
//		try {
//			String token = authHeader.substring(7).trim();
//			if (token.isEmpty()) {
//				return null;
//			}
//			// Adjust method name to match your JWT utility (e.g. extractEmail /
//			// extractUsername)
//			String userEmail = jwtUtil.extractUsername(token);
//			if (userEmail == null || userEmail.isBlank()) {
//				return null;
//			}
//			Users user = userRepository.findUserByEmail(userEmail);
//			return user != null ? user.getId() : null;
//		} catch (Exception ex) {
//			// Invalid or expired token should not block public product search
//			return null;
//		}
//	}

	private List<GenderFilter> getGenderFilters(List<Product> products, ProductFilterRequest filterRequest) {
		Set<String> presentGenders = new HashSet<>();
		for (Product product : products) {
			if (product.getGender() != null && !product.getGender().isBlank()) {
				presentGenders.add(product.getGender().toLowerCase());
			}
		}

		List<Gender> allGenders = genderRepository.findAllGender();
		String selectedGender = filterRequest.getGender();
		List<GenderFilter> filters = new ArrayList<>();

		for (Gender g : allGenders) {
			if (g.getName() != null && presentGenders.contains(g.getName().toLowerCase())) {
				GenderFilter filter = new GenderFilter();
				filter.setId(g.getId());
				filter.setName(g.getName());
				filter.setChecked(selectedGender != null && selectedGender.equalsIgnoreCase(g.getName()));
				filters.add(filter);
			}
		}

		return filters;
	}

	private List<CategoryFilter> getCategoryFilters(List<Product> products, ProductFilterRequest request) {
		Map<Long, Long> categoryCountMap = new LinkedHashMap<>();
		for (Product product : products) {
			Long catId = product.getCategoryId();
			if (catId != null) {
				Long existing = categoryCountMap.get(catId);
				categoryCountMap.put(catId, existing == null ? 1L : existing + 1L);
			}
		}

		List<Category> categories = categoryRepository.findAllById(categoryCountMap.keySet());
		List<Long> selectedCategoryIds = request.getCategoryIds();
		List<CategoryFilter> filters = new ArrayList<>();

		for (Category category : categories) {
			CategoryFilter filter = new CategoryFilter();
			filter.setId(category.getId());
			String displayName = (category.getMenuName() != null && !category.getMenuName().isBlank())
					? category.getMenuName()
					: category.getName();
			filter.setName(displayName);
			filter.setChecked(selectedCategoryIds != null && selectedCategoryIds.contains(category.getId()));
			filter.setCount(categoryCountMap.getOrDefault(category.getId(), 0L));
			filters.add(filter);
		}

		return filters;
	}

	private List<CategoryFilter> getBrandFilters(List<Product> products, ProductFilterRequest request) {
		Map<Long, Brand> brandMap = new LinkedHashMap<>();
		Map<Long, Long> brandCountMap = new HashMap<>();

		for (Product product : products) {
			Brand brand = product.getBrand();
			if (brand != null && brand.getId() != null) {
				brandMap.putIfAbsent(brand.getId(), brand);
				Long existing = brandCountMap.get(brand.getId());
				brandCountMap.put(brand.getId(), existing == null ? 1L : existing + 1L);
			}
		}

		List<String> selectedBrands = request.getBrands();
		List<CategoryFilter> filters = new ArrayList<>();

		for (Brand brand : brandMap.values()) {
			CategoryFilter filter = new CategoryFilter();
			filter.setId(brand.getId());
			filter.setName(brand.getName());
			filter.setChecked(selectedBrands != null && selectedBrands.contains(brand.getName()));
			filter.setCount(brandCountMap.getOrDefault(brand.getId(), 0L));
			filters.add(filter);
		}

		return filters;
	}

	private List<FilterOption> getColorFilters(List<Product> products, ProductFilterRequest request) {
		Map<String, Long> colorCountMap = new LinkedHashMap<>();

		for (Product product : products) {
			String colour = product.getColour();
			if (colour != null && !colour.isBlank()) {
				Long existing = colorCountMap.get(colour);
				colorCountMap.put(colour, existing == null ? 1L : existing + 1L);
			}
		}

		List<String> selectedColors = request.getColors();
		List<FilterOption> filters = new ArrayList<>();

		for (Map.Entry<String, Long> entry : colorCountMap.entrySet()) {
			FilterOption filter = new FilterOption();
			filter.setName(entry.getKey());
			filter.setChecked(selectedColors != null && selectedColors.contains(entry.getKey()));
			filter.setCount(entry.getValue());
			filters.add(filter);
		}

		return filters;
	}

	private List<FilterOption> getSizeFilters(List<Product> products, ProductFilterRequest request) {
		Set<String> uniqueSizes = new LinkedHashSet<>();

		for (Product product : products) {
			if (product.getVariants() != null) {
				for (ProductVariant variant : product.getVariants()) {
					if (variant.getSize() != null && !variant.getSize().isBlank()) {
						uniqueSizes.add(variant.getSize());
					}
				}
			}
		}

		List<String> selectedSizes = request.getSizes();
		List<FilterOption> filters = new ArrayList<>();

		for (String size : uniqueSizes) {
			FilterOption filter = new FilterOption();
			filter.setName(size);
			filter.setChecked(selectedSizes != null && selectedSizes.contains(size));
			filters.add(filter);
		}

		return filters;
	}

	private PriceFilter getPriceFilters(List<Product> products, ProductFilterRequest request) {
		PriceFilter filter = new PriceFilter();

		if (request.getMinPrice() == null && request.getMaxPrice() == null) {
			Double maxPrice = 0.0;
			for (Product product : products) {
				if (product.getVariants() != null) {
					for (ProductVariant variant : product.getVariants()) {
						if (variant.getPrice() != null && variant.getPrice() > maxPrice) {
							maxPrice = variant.getPrice();
						}
					}
				}
			}
			filter.setMinPrice(products.isEmpty() ? 0.0 : 100.0);
			filter.setMaxPrice(maxPrice);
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

	private List<BreadcrumbResponse> buildSearchBreadcrumb(String query) {
		List<BreadcrumbResponse> breadcrumbs = new ArrayList<>();

		BreadcrumbResponse home = new BreadcrumbResponse();
		home.setId(null);
		home.setName("Home");
		home.setSlug("/");
		breadcrumbs.add(home);

		if (query != null && !query.isBlank()) {
			BreadcrumbResponse searchCrumb = new BreadcrumbResponse();
			searchCrumb.setId(null);
			searchCrumb.setName("Search: " + query);
			searchCrumb.setSlug("/search/" + slugify(query));
			breadcrumbs.add(searchCrumb);
		}

		return breadcrumbs;
	}

	private ProductResponse convertToProductResponse(Product product, List<String> selectedSizes, Double minPrice,
			Double maxPrice, Long userId) {

		ProductResponse response = new ProductResponse();
		response.setProductId(product.getId());
		response.setName(product.getName());
		response.setProductUrl(buildProductUrl(product));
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

		// Variants
		if (product.getVariants() != null && !product.getVariants().isEmpty()) {
			List<String> availableSizes = new ArrayList<>();
			ProductVariant lowestVariant = null;

			for (ProductVariant variant : product.getVariants()) {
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

		// Reviews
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

		// Wishlist
		if (userId != null) {
			boolean isWishlist = wishlistRepository.existsByUserIdAndProductId(userId, product.getId());
			response.setIsWishlist(isWishlist);
		}

		response.setPopularityScore(null);

		return response;
	}

	private void sortProducts(List<ProductResponse> list, String sortParam) {
		if (sortParam == null || sortParam.isBlank()) {
			return;
		}

		switch (sortParam.toLowerCase()) {
		case "whats_new":
			list.sort(Comparator.comparing(ProductResponse::getAddedDate,
					Comparator.nullsLast(Comparator.reverseOrder())));
			break;
		case "price_asc":
			list.sort(Comparator.comparing(ProductResponse::getOfferPrice,
					Comparator.nullsLast(Comparator.naturalOrder())));
			break;
		case "price_desc":
			list.sort(Comparator.comparing(ProductResponse::getOfferPrice,
					Comparator.nullsLast(Comparator.reverseOrder())));
			break;
		case "discount":
			list.sort(Comparator.comparing(ProductResponse::getDiscount,
					Comparator.nullsLast(Comparator.reverseOrder())));
			break;
		case "rating":
			list.sort(
					Comparator.comparing(ProductResponse::getRating, Comparator.nullsLast(Comparator.reverseOrder())));
			break;
		case "popularity":
			list.sort(Comparator.comparing(ProductResponse::getCount, Comparator.nullsLast(Comparator.reverseOrder())));
			break;
		default:
			break;
		}
	}

	private boolean hasActiveFilters(ProductFilterRequest req) {
		return (req.getCategoryIds() != null && !req.getCategoryIds().isEmpty())
				|| (req.getGender() != null && !req.getGender().isBlank())
				|| (req.getBrands() != null && !req.getBrands().isEmpty())
				|| (req.getColors() != null && !req.getColors().isEmpty())
				|| (req.getSizes() != null && !req.getSizes().isEmpty()) || req.getMinPrice() != null
				|| req.getMaxPrice() != null || (req.getDiscount() != null && req.getDiscount() > 0);
	}

	private String buildProductUrl(Product product) {
		List<String> pathSegments = new ArrayList<>();

		String gender = product.getGender();
		if (gender != null && !gender.isBlank()) {
			pathSegments.add(slugify(gender));
		}

		Long categoryId = product.getCategoryId();
		if (categoryId != null) {
			List<Category> hierarchy = new ArrayList<>();
			Category current = categoryRepository.findById(categoryId).orElse(null);

			while (current != null) {
				hierarchy.add(current);
				if (current.getParentId() == null) {
					break;
				}
				current = categoryRepository.findById(current.getParentId()).orElse(null);
			}

			Collections.reverse(hierarchy);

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

	private String slugify(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		return value.toLowerCase().trim().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
	}

	private ProductListingResponse buildEmptyResponse(String query) {
		ProductMetadata metadata = new ProductMetadata();
		metadata.setTotalItems(0L);
		metadata.setBreadcrumb(buildSearchBreadcrumb(query));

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
