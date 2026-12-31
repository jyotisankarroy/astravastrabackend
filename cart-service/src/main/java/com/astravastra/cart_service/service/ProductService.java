package com.astravastra.cart_service.service;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.astravastra.cart_service.dto.ProductStatusResponse;
import com.astravastra.cart_service.entity.Users;
import com.astravastra.cart_service.repository.CartItemRepository;
import com.astravastra.cart_service.repository.UserRepository;
import com.astravastra.cart_service.repository.WishlistRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ProductService {
	
	private final UserRepository userRepository;
	private final WishlistRepository wishlistRepository;
	private final CartItemRepository cartItemRepository;
	
	public List<ProductStatusResponse> getProductStatuses(List<Long> productIds, String userEmail) {
		// Validate userEmail and fetch userId
		Long userId = null;
		if (userEmail != null && !userEmail.isBlank()) {
			Users user = userRepository.findUserByEmail(userEmail);
			if (user != null) {
				userId = user.getId();
			}
		}

		// If user is not logged in or doesn't exist, return false for all products
		if (userId == null) {
			return productIds.stream().map(id -> new ProductStatusResponse(id, false, false)).toList();
		}

		// Fetch matching IDs in bulk using userId
		Set<Long> wishlistProductIds = wishlistRepository.findProductIdsByUserIdlAndProductIdIn(userId, productIds);
		Set<Long> cartProductIds = cartItemRepository.findProductIdsByUserIdAndProductIdIn(userId, productIds);

		return productIds
				.stream().map(id -> ProductStatusResponse.builder().productId(id)
						.isWishlist(wishlistProductIds.contains(id)).isCart(cartProductIds.contains(id)).build())
				.toList();
	}

}
