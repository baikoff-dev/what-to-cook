package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.telegram.client.TelegramBotApiClient;
import io.github.baikoff.whattocook.telegram.config.TelegramProperties;
import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import io.github.baikoff.whattocook.telegram.model.TelegramPhoto;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.ObjectMapper;

class TelegramMessageLengthAcceptanceTest {

	@ParameterizedTest(name = "Длинная карточка сохраняет предупреждения и Unicode, фотография — {0}")
	@ValueSource(booleans = {true, false})
	void longCardIsDeliveredWithoutLosingText(boolean withPhoto) throws IOException {
		var receivedTexts = new CopyOnWriteArrayList<String>();
		var receivedButtons = new CopyOnWriteArrayList<Boolean>();
		var mapper = new ObjectMapper();
		var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/bottest/sendPhoto", exchange -> {
			var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			var start = body.indexOf("\r\n\r\n", body.indexOf("name=\"caption\"")) + 4;
			var end = body.indexOf("\r\n--", start);
			receivedTexts.add(body.substring(start, end));
			receivedButtons.add(body.contains("NEXT_PRODUCT"));
			respond(exchange);
		});
		server.createContext("/bottest/sendMessage", exchange -> {
			var body = mapper.readTree(new String(
					exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			receivedTexts.add(body.path("text").asText());
			receivedButtons.add(body.has("reply_markup"));
			respond(exchange);
		});
		server.start();
		try {
			var properties = new TelegramProperties();
			properties.setToken("test");
			properties.setApiBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
			var client = new TelegramBotApiClient(properties, mapper);
			var text = "я".repeat(1023) + "🍽\n"
					+ "⚠ Ограничения: " + "Важное предупреждение. ".repeat(120)
					+ "\nНе хватает: молоко\n" + "Описание блюда. ".repeat(350)
					+ "\nПоследнее предупреждение сохранено ✅";
			var photo = withPhoto
					? new TelegramPhoto("cover.jpg", "image/jpeg", new byte[]{1, 2, 3})
					: null;

			client.sendMessage(new TelegramOutgoingMessage(
					42, text, List.of(new TelegramButton("Другой вариант", "NEXT_PRODUCT")), photo));

			assertThat(receivedTexts).hasSizeGreaterThan(1);
			assertThat(String.join("", receivedTexts))
					.as("Полный текст карточки должен сохраниться во всех отправленных частях")
					.isEqualTo(text);
			for (int index = 0; index < receivedTexts.size(); index++) {
				var part = receivedTexts.get(index);
				var limit = withPhoto && index == 0 ? 1024 : 4096;
				assertThat(part).isNotBlank().hasSizeLessThanOrEqualTo(limit);
				assertThat(StandardCharsets.UTF_8.newEncoder().canEncode(part))
						.as("Граница сообщения не должна разрывать Unicode-символ")
						.isTrue();
				assertThat(receivedButtons.get(index))
						.isEqualTo(withPhoto ? index == 0 : index == receivedTexts.size() - 1);
			}
		} finally {
			server.stop(0);
		}
	}

	private void respond(HttpExchange exchange) throws IOException {
		var response = "{\"ok\":true,\"result\":true}".getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", "application/json");
		exchange.sendResponseHeaders(200, response.length);
		try (var output = exchange.getResponseBody()) {
			output.write(response);
		}
	}
}
