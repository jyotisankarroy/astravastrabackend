package com.astravastra.cart_service.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.astravastra.cart_service.entity.CartItem;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Long> {

	Optional<CartItem> findByUserIdAndVariantIdAndProductId(Long userId, Long variantId, Long productId);
	
	Optional<CartItem> findByIdAndUserId(Long cartItemId, Long userId);

	List<CartItem> findByUserId(Long userId);

	void deleteByIdAndUserId(Long cartItemId, Long id);

	@Query(value = "SELECT ci.product_id FROM cart_items ci WHERE ci.user_id = :userId AND ci.product_id IN :productIds", nativeQuery = true)
	Set<Long> findProductIdsByUserIdAndProductIdIn(@Param("userId") Long userId,
			@Param("productIds") List<Long> productIds);
	
}
