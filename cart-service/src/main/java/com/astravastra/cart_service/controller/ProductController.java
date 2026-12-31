package com.astravastra.cart_service.controller;

import lombok.RequiredArgsConstructor;

import java.util.Collections;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.astravastra.cart_service.dto.ProductStatusRequest;
import com.astravastra.cart_service.dto.ProductStatusResponse;
import com.astravastra.cart_service.service.ProductService;

@RestController
@RequestMapping("/api/product")
@RequiredArgsConstructor
public class ProductController {

	private final ProductService productService;

	@PostMapping("/status")
	public ResponseEntity<List<ProductStatusResponse>> getProductStatuses(@RequestHeader("X-Auth-User-Email") String userEmail, @RequestBody ProductStatusRequest request) {

		if (request == null || request.getProductIds() == null || request.getProductIds().isEmpty()) {
	        return ResponseEntity.ok(Collections.emptyList());
	    }
		
		List<ProductStatusResponse> response = productService.getProductStatuses(request.getProductIds(), userEmail);
		
	    return ResponseEntity.ok(response);
	}

}
