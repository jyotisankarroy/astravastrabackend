package com.astravastra.catalog_service.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.astravastra.catalog_service.dto.ProductFilterRequest;
import com.astravastra.catalog_service.dto.ProductListingResponse;
import com.astravastra.catalog_service.dto.ResponseDto;
import com.astravastra.catalog_service.service.ProductSearchService;
import com.astravastra.catalog_service.service.ProductService;
import com.astravastra.catalog_service.util.JwtUtil;

@RestController
@RequestMapping("/api/products")
public class ProductController {

	@Autowired
	private JwtUtil jwtUtil;

	private final ProductService productService;
	
	private final ProductSearchService productSearchService;

	public ProductController(ProductService productService, ProductSearchService productSearchService) {
		this.productService = productService;
		this.productSearchService = productSearchService;
	}

	@PostMapping("/filter/categoryid/{categoryId}/limit/{limit}/offset/{offset}")
	public ResponseEntity<ProductListingResponse> getProducts(@PathVariable Long categoryId, @PathVariable int limit,
			@PathVariable int offset, @RequestBody ProductFilterRequest filterRequest,
			@RequestHeader(value = "Authorization", required = false) String authHeader) {

		String userEmail = null;

		if (authHeader != null && authHeader.startsWith("Bearer ")) {
			String token = authHeader.substring(7);
			userEmail = jwtUtil.extractEmail(token);
		}

		ProductListingResponse response = productService.getProductsByCategory(filterRequest, categoryId, offset, limit,
				userEmail);

		return ResponseEntity.ok(response);
	}

	@GetMapping("/{productId}/details")
	public ResponseEntity<ResponseDto> getProductDetails(@PathVariable Long productId,
			@RequestHeader(value = "Authorization", required = false) String authHeader) {
		
		String userEmail = null;

		if (authHeader != null && authHeader.startsWith("Bearer ")) {
			String token = authHeader.substring(7);
			userEmail = jwtUtil.extractEmail(token);
		}

		ResponseDto response = productService.getProductDetails(productId, userEmail);

		return ResponseEntity.ok(response);
	}
	
	// Initial search from header search bar:
    // GET /api/v1/products/search?q=yellow+shirt&page=1&size=20&sort=recommended
    @GetMapping("/search")
    public ResponseEntity<ProductListingResponse> searchProducts(
            @RequestParam(name = "q") String query,
            @RequestParam(name = "limit", defaultValue = "1") int page,
            @RequestParam(name = "offset", defaultValue = "20") int size,
            @RequestParam(name = "sort", defaultValue = "recommended") String sort) {

    	ProductListingResponse response = productSearchService.searchProducts(query, null, page, size, sort);
    	
        return ResponseEntity.ok(response);
    }

    // Filtered search when user selects sidebar filters on the search results page:
    // POST /api/v1/products/search?q=shirt&page=1&size=20&sort=price_asc
    @PostMapping("/search")
    public ResponseEntity<ProductListingResponse> searchProducts(
            @RequestParam(name = "q") String query,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", defaultValue = "recommended") String sort,
            @RequestBody(required = false) ProductFilterRequest filterRequest) {

    	ProductListingResponse response = productSearchService.searchProducts(query, filterRequest, page, size, sort);
    	
        return ResponseEntity.ok(response);
    }

}
