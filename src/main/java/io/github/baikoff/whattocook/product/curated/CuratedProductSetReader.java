package io.github.baikoff.whattocook.product.curated;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class CuratedProductSetReader {
	private static final int MAX_BYTES = 2 * 1024 * 1024;
	private static final Pattern NUMBERS = Pattern.compile("\\d+(?:[.,]\\d+)?");
	private final ResourceLoader resources;
	private final ObjectMapper mapper;
	public CuratedProductSetReader(ResourceLoader resources, ObjectMapper mapper) {
		this.resources = resources; this.mapper = mapper;
	}
	public CuratedProductSet read(String location) {
		if (location == null || (!location.startsWith("classpath:") && !location.startsWith("file:"))) {
			throw invalid("Нужен локальный файл или classpath-ресурс русского набора");
		}
		try {
			byte[] bytes;
			if (location.startsWith("file:")) {
				var uri = URI.create(location);
				if (uri.getAuthority() != null || uri.getRawQuery() != null || uri.getFragment() != null) throw invalid("Нужен локальный файл без сетевого адреса");
				var path = Path.of(uri);
				if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) throw invalid("Набор должен быть локальным файлом до 2 МБ");
				try (var input = Files.newInputStream(path)) { bytes = input.readNBytes(MAX_BYTES + 1); }
			} else {
				try (var input = resources.getResource(location).getInputStream()) { bytes = input.readNBytes(MAX_BYTES + 1); }
			}
			return parse(bytes);
		} catch (IOException exception) {
			throw invalid("Не удалось прочитать локальный русский набор продуктов");
		}
	}
	public CuratedProductSet parse(byte[] bytes) {
		if (bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid("Пустой или слишком большой русский набор");
		var root = mapper.readTree(bytes);
		fields(root, Set.of("schemaVersion", "datasetVersion", "source", "products"));
		if (!root.path("schemaVersion").isIntegralNumber() || !root.path("schemaVersion").bigIntegerValue().equals(BigInteger.ONE)) throw invalid("Неизвестная версия формата набора");
		var version = code(root.path("datasetVersion"), 100);
		var source = root.path("source");
		fields(source, Set.of("code", "dataset", "version"));
		var origin = new CuratedProductSet.Source(code(source.path("code"), 50), code(source.path("dataset"), 50), code(source.path("version"), 100));
		var array = root.path("products");
		if (!array.isArray() || array.isEmpty() || array.size() > 1000) throw invalid("В наборе должно быть от 1 до 1000 описаний");
		var ids = new HashSet<String>();
		var products = new ArrayList<CuratedProductSet.Entry>();
		for (var node : array) {
			fields(node, Set.of("externalId", "originalName", "originalCategory", "nameRu", "categoryRu", "aliases"));
			var id = text(node.path("externalId"), 100, false);
			if (!id.matches("[1-9][0-9]{0,17}") || !ids.add(id)) throw invalid("Внешний ID некорректен или повторяется в русском наборе");
			var name = text(node.path("originalName"), 1000, false);
			var category = text(node.path("originalCategory"), 300, true);
			var nameRu = russian(node.path("nameRu"), 1000);
			if (!numberTokens(name).equals(numberTokens(nameRu))) throw invalid("Русское название меняет или теряет числа исходного описания: " + id);
			var categoryRu = category == null ? text(node.path("categoryRu"), 300, true) : russian(node.path("categoryRu"), 300);
			if (category == null && categoryRu != null) throw invalid("Нельзя добавлять категорию, которой нет в источнике");
			var aliases = node.path("aliases");
			if (!aliases.isArray() || aliases.size() > 10) throw invalid("Ожидается до 10 русских синонимов");
			products.add(new CuratedProductSet.Entry(id, name, category, nameRu, categoryRu,
					aliases.valueStream().map(alias -> russian(alias, 150)).distinct().toList()));
		}
		try { return new CuratedProductSet(version, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), origin, products); }
		catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("SHA-256 недоступен", exception); }
	}
	private void fields(JsonNode node, Set<String> allowed) {
		if (!node.isObject() || !allowed.equals(node.propertyNames())) throw invalid("Набор содержит неизвестные или пропущенные поля");
	}
	private java.util.List<String> numberTokens(String value) {
		return NUMBERS.matcher(value).results().map(match -> match.group().replace(',', '.')).sorted().toList();
	}
	private String code(JsonNode node, int limit) {
		var value = text(node, limit, false);
		if (!value.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) throw invalid("Некорректная версия или код источника русского набора");
		return value;
	}
	private String russian(JsonNode node, int limit) {
		var value = text(node, limit, false);
		if (!value.matches("(?s).*[А-Яа-яЁё].*")) throw invalid("Название, категория и синонимы должны содержать русский текст");
		return value;
	}
	private String text(JsonNode node, int limit, boolean nullable) {
		if (nullable && node.isNull()) return null;
		if (!node.isString()) throw invalid("Поле русского набора должно быть строкой");
		var value = node.asString();
		if (value.isBlank() || value.length() > limit || value.codePoints().anyMatch(Character::isISOControl)) throw invalid("Некорректное текстовое поле русского набора");
		return value;
	}
	private IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }
}
