package com.astravastra.cart_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.astravastra.cart_service.entity.Wishlist;

@Repository
public interface WishlistRepository extends JpaRepository<Wishlist, Long> {

    List<Wishlist> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Wishlist> findByUserIdAndProductId(Long userId, Long productId);

    boolean existsByUserIdAndProductId(Long userId, Long productId);

    Optional<Wishlist> findByIdAndUserId(Long id, Long userId);

    void deleteByUserIdAndProductId(Long userId, Long productId);

    void deleteByUserId(Long userId);

    @Query(value = "SELECT w.product_id FROM wishlist w WHERE w.user_id = :userId AND w.product_id IN :productIds", nativeQuery = true)
	Set<Long> findProductIdsByUserIdlAndProductIdIn(@Param("userId") Long userId,
			@Param("productIds") List<Long> productIds);

}
