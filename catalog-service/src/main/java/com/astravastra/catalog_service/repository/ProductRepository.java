package com.astravastra.catalog_service.repository;

import java.util.List;
import java.util.Map;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.astravastra.catalog_service.entity.Brand;
import com.astravastra.catalog_service.entity.Product;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
	
	@Query("SELECT b.id, b.name, COUNT(p.id) FROM Product p JOIN p.brand b "
			+ "WHERE p.id IN :productIds GROUP BY b.id, b.name")
	List<Object[]> countBrandsByProductIds(@Param("productIds") List<Long> productIds);

	@Query("SELECT p.categoryId, COUNT(p.id) FROM Product p "
			+ "WHERE p.id IN :productIds AND p.categoryId IS NOT NULL GROUP BY p.categoryId")
	List<Object[]> countCategoriesByProductIds(@Param("productIds") List<Long> productIds);

	@Query("SELECT p.colour, COUNT(p.id) FROM Product p "
			+ "WHERE p.id IN :productIds AND p.colour IS NOT NULL AND p.colour <> '' GROUP BY p.colour")
	List<Object[]> countColoursByProductIds(@Param("productIds") List<Long> productIds);

	@Query("SELECT DISTINCT LOWER(p.gender) FROM Product p "
			+ "WHERE p.id IN :productIds AND p.gender IS NOT NULL AND p.gender <> ''")
	List<String> findDistinctGendersByProductIds(@Param("productIds") List<Long> productIds);

	@Query("SELECT DISTINCT v.size FROM ProductVariant v "
			+ "WHERE v.product.id IN :productIds AND v.active = true AND v.size IS NOT NULL AND v.size <> ''")
	List<String> findDistinctSizesByProductIds(@Param("productIds") List<Long> productIds);

	@Query("SELECT MAX(v.price) FROM ProductVariant v " + "WHERE v.product.id IN :productIds AND v.active = true")
	Double findMaxPriceByProductIds(@Param("productIds") List<Long> productIds);

	@Query("""
		    SELECT p
		    FROM Product p
		    LEFT JOIN p.brand b
		    LEFT JOIN p.variants v
		    WHERE p.categoryId IN :categoryIds
		      AND p.status = 'ACTIVE'
		      AND p.parentId IS NULL
		      AND (:gender IS NULL OR LOWER(p.gender) = LOWER(:gender))
		      AND (:brandsEnabled = FALSE OR b.name IN :brands)
		      AND (:colorsEnabled = FALSE OR p.colour IN :colors)
		      AND (:sizesEnabled = FALSE OR v.size IN :sizes)
		      AND (:minPrice IS NULL OR v.price >= :minPrice)
		      AND (:maxPrice IS NULL OR v.price <= :maxPrice)
		      AND (:minDiscount IS NULL OR p.discountPercentage >= :minDiscount)
		      GROUP BY p
		      ORDER BY
			  CASE WHEN :sort = 'price_asc' THEN MIN(v.price) END ASC,
			  CASE WHEN :sort = 'price_desc' THEN MIN(v.price) END DESC,
			  CASE WHEN :sort = 'discount' THEN p.discountPercentage END DESC,
			  CASE WHEN :sort = 'whats_new' THEN p.addedDate END DESC,
		      p.id DESC LIMIT :limit OFFSET :offset
		    """)
		List<Product> findFilteredProducts(
		        @Param("categoryIds") List<Long> categoryIds,
		        @Param("brands") List<String> brands,
		        @Param("brandsEnabled") boolean brandsEnabled,
		        @Param("gender") String gender,
		        @Param("colors") List<String> colors,
		        @Param("colorsEnabled") boolean colorsEnabled,
		        @Param("sizes") List<String> sizes,
		        @Param("sizesEnabled") boolean sizesEnabled,
		        @Param("minPrice") Double minPrice,
		        @Param("maxPrice") Double maxPrice,
		        @Param("minDiscount") Integer minDiscount,
		        @Param("sort") String sort,
		        @Param("offset") int offset,
		        @Param("limit") int limit
		);

	@Query(value = "SELECT COUNT(*) FROM products WHERE category_id IN :categoryIds AND status = 'ACTIVE'", nativeQuery = true)
	Long countProductsByCategoryIds(@Param("categoryIds") List<Long> categoryIds);

	@Query(value = "SELECT DISTINCT b.* FROM products p JOIN brands b ON b.id = p.brand_id "
			+ "WHERE p.category_id IN :categoryIds AND p.status = 'ACTIVE'", nativeQuery = true)
	List<Brand> findBrandsByCategoryIds(@Param("categoryIds") List<Long> categoryIds);

	@Query(value = "SELECT DISTINCT p.colour FROM products p WHERE p.category_id IN :categoryIds AND p.status = 'ACTIVE'", nativeQuery = true)
	List<String> findColorsByCategoryIds(@Param("categoryIds") List<Long> categoryIds);

	@Query(value = "SELECT DISTINCT pv.size FROM product_variants pv JOIN products p on p.id = pv.product_id "
			+ "WHERE p.category_id IN :categoryIds AND p.status = 'ACTIVE'", nativeQuery = true)
	List<String> findSizesByCategoryIds(@Param("categoryIds") List<Long> categoryIds);

//	@Query(value = "SELECT MIN(pv.price) FROM product_variants pv JOIN products p on p.id = pv.product_id "
//			+ "WHERE p.category_id IN :categoryIds AND p.status = 'ACTIVE'", nativeQuery = true)
//	Double findMinPrice(@Param("categoryIds") List<Long> categoryIds);

	@Query(value = "SELECT MAX(pv.price) FROM product_variants pv JOIN products p on p.id = pv.product_id "
			+ "WHERE p.category_id IN :categoryIds AND p.status = 'ACTIVE'", nativeQuery = true)
	Double findMaxPrice(@Param("categoryIds") List<Long> categoryIds);

	@Query(value = "SELECT COUNT(*) FROM products WHERE category_id =:categoryId AND status = 'ACTIVE'", nativeQuery = true)
	Long countProductsByCategoryId(@Param("categoryId") Long categoryId);
	
	@Query(value = "SELECT COUNT(*) FROM products p WHERE p.colour =:color AND p.status = 'ACTIVE'", nativeQuery = true)
	Long countProductsByColor(@Param("color") String color);
	
	@Query(value = "SELECT COUNT(*) FROM products p "
			+ "JOIN brands b ON b.id = p.brand_id WHERE b.id =:brandId AND p.status = 'ACTIVE'", nativeQuery = true)
	Long countProductsByBrandId(@Param("brandId") Long brandId);

	@Query(value = "SELECT * FROM products WHERE parent_id =:productId", nativeQuery = true)
	List<Product> findByParentId(@Param("productId") Long productId);

	@Query(value = "SELECT "
			+ "p.id, "
			+ "p.name, "
			+ "p.slug, "
			+ "p.colour, "
			+ "b.name AS brand_name, "
			+ "img.image_url AS primary_image, "
			+ "MIN(v.price) AS original_price, "
			+ "MIN(v.offer_price) AS offer_price, "
			+ "MAX(ROUND(((v.price - v.offer_price) / v.price) * 100)) AS max_discount_pct, "
			+ "ROUND(COALESCE(AVG(r.rating), 0), 2) AS avg_rating, "
			+ "COUNT(DISTINCT r.id) AS recent_reviews, "
			+ "ROUND( "
			+ "        (COALESCE(AVG(r.rating), 0) * LOG10(COUNT(DISTINCT r.id) + 1)) "
			+ "        + (MAX((v.price - v.offer_price) / v.price) * 2), "
			+ "        2 "
			+ "    ) AS trending_score "
			+ "FROM products p "
			+ "JOIN brands b ON b.id = p.brand_id AND b.is_active = 1 "
			+ "JOIN product_variants v ON v.product_id = p.id "
			+ "LEFT JOIN product_images img ON img.product_id = p.id AND img.is_primary = 1 "
			+ "LEFT JOIN product_reviews r ON r.product_id = p.id "
			+ "AND r.is_approved = 1 "
			+ "AND r.review_date >= NOW() - INTERVAL 90 DAY "
			+ "WHERE p.status = 'ACTIVE' "
			+ "  AND p.parent_id IS NULL "
			+ "GROUP BY "
			+ "p.id, p.name, p.slug, p.colour, b.name, img.image_url "
			+ "HAVING SUM(v.stock_quantity) > 0 "
			+ "ORDER BY trending_score DESC, recent_reviews DESC "
			+ "LIMIT 10", nativeQuery = true)
	List<Map<String, Object>> findTrendingProducts();
	
	@Query(value = "SELECT "
			+ "p.id, "
			+ "p.name, "
			+ "p.slug, "
			+ "p.colour, "
			+ "b.name AS brand_name, "
			+ "img.image_url AS primary_image, "
			+ "MIN(v.price) AS original_price, "
			+ "MIN(v.offer_price) AS offer_price, "
			+ "MAX(ROUND(((v.price - v.offer_price) / v.price) * 100)) AS max_discount_pct, "
			+ "ROUND(COALESCE(AVG(r.rating), 0), 2) AS avg_rating, "
			+ "COUNT(DISTINCT r.id) AS total_reviews "
			+ "FROM products p "
			+ "JOIN brands b ON b.id = p.brand_id AND b.is_active = 1 "
			+ "JOIN product_variants v ON v.product_id = p.id "
			+ "AND v.price > 0 "
			+ "AND v.offer_price < v.price "
			+ "AND v.stock_quantity > 0 "
			+ "LEFT JOIN product_images img ON img.product_id = p.id AND img.is_primary = 1 "
			+ "LEFT JOIN product_reviews r ON r.product_id = p.id AND r.is_approved = 1 "
			+ "WHERE p.status = 'ACTIVE' "
			+ "AND p.parent_id IS NULL "
			+ "GROUP BY p.id, p.name, p.slug, p.colour, b.name, img.image_url "
			+ "ORDER BY max_discount_pct DESC, avg_rating DESC "
			+ "LIMIT 10", nativeQuery = true)
	List<Map<String, Object>> findDiscountedProducts();

}
