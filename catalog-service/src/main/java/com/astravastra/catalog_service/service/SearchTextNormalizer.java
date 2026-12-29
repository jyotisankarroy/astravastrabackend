package com.astravastra.catalog_service.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SearchTextNormalizer {

	private static final Set<String> KEEP_TRAILING_S = new HashSet<>(
			Arrays.asList("jeans", "shorts", "leggings", "jeggings", "trousers", "joggers", "pants", "sunglasses",
					"glasses", "briefs", "boxers"));

	public static List<String> tokenizeQuery(String rawQuery) {
		if (rawQuery == null || rawQuery.isBlank()) {
			return new ArrayList<>();
		}

		String cleaned = rawQuery.replace("+", " ").toLowerCase().trim();
		// Normalize common multi-word compounds before splitting
		cleaned = cleaned.replaceAll("\\bt[\\s-]+shirts?\\b", "tshirt");
		cleaned = cleaned.replaceAll("\\bsweat[\\s-]+shirts?\\b", "sweatshirt");
		cleaned = cleaned.replaceAll("\\btrack[\\s-]+pants?\\b", "trackpant");
		cleaned = cleaned.replaceAll("\\bflip[\\s-]+flops?\\b", "flipflop");
		cleaned = cleaned.replace("-", "");
		cleaned = cleaned.replace("'", "");
		cleaned = cleaned.replaceAll("[^a-z0-9\\s]", " ").trim();

		if (cleaned.isEmpty()) {
			return new ArrayList<>();
		}

		String[] rawParts = cleaned.split("\\s+");
		List<String> tokens = new ArrayList<>();
		for (String part : rawParts) {
			String stem = singularize(part);
			if (!stem.isEmpty() && !tokens.contains(stem)) {
				tokens.add(stem);
			}
		}
		return tokens;
	}

	public static String singularize(String token) {
		if (token == null || token.length() <= 3 || KEEP_TRAILING_S.contains(token)) {
			return token == null ? "" : token;
		}
		// e.g. dresses -> dress, watches -> watch, boxes -> box
		if (token.endsWith("shes") || token.endsWith("ches") || token.endsWith("xes") || token.endsWith("sses")
				|| token.endsWith("zes")) {
			return token.substring(0, token.length() - 2);
		}
		// e.g. tshirts -> tshirt, shirts -> shirt, shoes -> shoe (avoid dress/plus/basis)
		if (token.endsWith("s") && !token.endsWith("ss") && !token.endsWith("us") && !token.endsWith("is")) {
			return token.substring(0, token.length() - 1);
		}
		return token;
	}

	/**
	 * Normalizes a text string for word-start matching:
	 * "Men's Printed T-Shirt" -> " mens printed tshirt "
	 */
	public static String normalizeForWordMatch(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		String normalized = value.toLowerCase().replace("-", "").replace("'", "");
		normalized = normalized.replaceAll("[^a-z0-9\\s]", " ").replaceAll("\\s+", " ").trim();
		return " " + normalized + " ";
	}

	/**
	 * Word-start match in Java:
	 * matchesNormalizedText("T-Shirts", "tshirt") -> true
	 * matchesNormalizedText("Sweatshirts", "tshirt") -> false
	 * matchesNormalizedText("Women Western Wear", "men") -> false
	 */
	public static boolean matchesNormalizedText(String text, String token) {
		if (text == null || text.isBlank() || token == null || token.isBlank()) {
			return false;
		}
		String paddedText = normalizeForWordMatch(text);
		for (String variant : getTokenVariants(token)) {
			if (paddedText.contains(" " + variant)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * SQL LIKE patterns with a leading space for word-start matching.
	 * e.g. "tshirt" -> ["% tshirt%", "% t shirt%"]
	 */
	public static List<String> getSqlWordStartPatterns(String token) {
		List<String> patterns = new ArrayList<>();
		for (String variant : getTokenVariants(token)) {
			patterns.add("% " + variant + "%");
		}
		return patterns;
	}

	private static List<String> getTokenVariants(String token) {
		List<String> variants = new ArrayList<>();
		variants.add(token);

		if ("tshirt".equals(token)) {
			variants.add("t shirt");
		} else if ("tee".equals(token)) {
			variants.add("tshirt");
			variants.add("t shirt");
		} else if ("sweatshirt".equals(token)) {
			variants.add("sweat shirt");
		}

		return variants;
	}
}

