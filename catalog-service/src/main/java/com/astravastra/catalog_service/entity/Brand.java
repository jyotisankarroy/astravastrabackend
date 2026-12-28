package com.astravastra.catalog_service.entity;

import org.hibernate.annotations.BatchSize;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "brands")
@BatchSize(size = 50)
@Data
public class Brand {
	
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @Column(name = "logo_url")
    private String logoUrl;
    
    @Column(name = "is_active")
    private Boolean isActive;
    
}
