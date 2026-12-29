package com.astravastra.catalog_service.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SearchSuggestionItem {
	
	private String label;
	private String query;
	private String type;
	private Long categoryId;
	private String gender;
	private String brand;
	private String colour;
	private String size;
	private Double maxPrice;

}
