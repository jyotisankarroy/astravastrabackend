package com.astravastra.catalog_service.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.astravastra.catalog_service.entity.CartItem;

import java.util.List;
import java.util.Optional;

@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Long> {

	Optional<CartItem> findByUserIdAndVariantIdAndProductId(Long userId, Long variantId, Long productId);

	Optional<CartItem> findByIdAndUserId(Long cartItemId, Long userId);

	List<CartItem> findByUserId(Long userId);

	void deleteByIdAndUserId(Long cartItemId, Long id);

}
