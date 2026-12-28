package com.astravastra.catalog_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Entity
@Table(name = "product_variants")
@Data
@EqualsAndHashCode(of = "id")
@ToString(exclude = "product")
public class ProductVariant {
	@Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    private String sku;

    private String size;

    private Double price;
    
    @Column(name = "offer_price")
    private Double offerPrice;

    @Column(name = "stock_quantity")
    private Integer stockQuantity;
    
    @Column(name = "is_active")
    private Boolean active;
    
}
