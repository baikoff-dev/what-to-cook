package io.github.baikoff.whattocook.food.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.food.config.FoodAssistantProperties;
import io.github.baikoff.whattocook.food.service.FoodDraftException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class OllamaFoodDraftClientTest {
	private static final String VALID = """
			{"dish":"Суп","ingredients":[
			 {"name":"Капуста","reported_quantity":null,"uncertainties":["Вес неизвестен"]}],
			 "cookware_capacity_l":5,"finished_yield_l":null,"process_facts":["Варился"]}
			""";

	@Test
	@DisplayName("Клиент передаёт исходный текст, а неизвестные количества не превращает в нули")
	void preservesUnknownValuesAndOriginalDescription() throws Exception {
		try (var api = new FakeOllama(VALID); var client = api.client(Duration.ofSeconds(2))) {
			var description = " Капуста неизвестного веса\nв кастрюле. ";
			var draft = client.parse(description);
			assertThat(draft.ingredients()).singleElement().satisfies(item -> assertThat(item.reportedQuantity()).isNull());
			assertThat(draft.finishedYieldLiters()).isNull();
			assertThat(draft.cookwareCapacityLiters()).isEqualByComparingTo("5");
			var request = api.mapper.readTree(api.request);
			assertThat(request.path("model").asString()).isEqualTo("qwen3.5:9b-q4_K_M");
			assertThat(request.path("think").asBoolean()).isFalse();
			assertThat(request.path("stream").asBoolean()).isFalse();
			assertThat(request.path("messages").get(1).path("content").asString()).isEqualTo(description);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"неизвестно", "не указано", "по вкусу", "не знаю", "количество неизвестно", "вес не указан", "неизвестное количество"})
	@DisplayName("Текстовые обозначения отсутствующего количества нормализуются в null")
	void normalizesUnknownQuantity(String quantity) throws Exception {
		try (var api = new FakeOllama(VALID.replace("\"reported_quantity\":null", "\"reported_quantity\":\"" + quantity + "\""));
				var client = api.client(Duration.ofSeconds(2))) {
			assertThat(client.parse("Капуста").ingredients().getFirst().reportedQuantity()).isNull();
		}
	}

	@Test
	@DisplayName("Повтор названия продукта не считается его количеством")
	void productNameIsNotAQuantity() throws Exception {
		try (var api = new FakeOllama(VALID.replace("\"reported_quantity\":null", "\"reported_quantity\":\"КАПУСТА\""));
				var client = api.client(Duration.ofSeconds(2))) {
			assertThat(client.parse("Капуста").ingredients().getFirst().reportedQuantity()).isNull();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"не JSON", "{}",
			"{\"dish\":\"Суп\",\"ingredients\":[],\"cookware_capacity_l\":null,\"finished_yield_l\":null,\"process_facts\":[]}",
			"{\"dish\":\"Суп\",\"ingredients\":[{\"name\":\"Свёкла\",\"reported_quantity\":null,\"uncertainties\":[]},{\"name\":\"СВЕКЛА\",\"reported_quantity\":null,\"uncertainties\":[]}],\"cookware_capacity_l\":null,\"finished_yield_l\":null,\"process_facts\":[]}"
	})
	@DisplayName("Сломанный ответ и повторяющиеся ингредиенты отклоняются")
	void rejectsInvalidResponse(String content) throws Exception {
		try (var api = new FakeOllama(content); var client = api.client(Duration.ofSeconds(2))) {
			assertInvalid(client);
		}
	}

	@Test
	@DisplayName("Отрицательный объём не становится выходом блюда")
	void rejectsNegativeYield() throws Exception {
		try (var api = new FakeOllama(VALID.replace("\"finished_yield_l\":null", "\"finished_yield_l\":-1"));
				var client = api.client(Duration.ofSeconds(2))) {
			assertInvalid(client);
		}
	}

	@Test
	@DisplayName("Число вместо исходного количества с единицей не принимается")
	void rejectsQuantityWithoutUnit() throws Exception {
		try (var api = new FakeOllama(VALID.replace("\"reported_quantity\":null", "\"reported_quantity\":100"));
				var client = api.client(Duration.ofSeconds(2))) {
			assertInvalid(client);
		}
	}

	@Test
	@DisplayName("Обрезанный по лимиту ответ не показывается как готовый черновик")
	void rejectsTruncatedAnswer() throws Exception {
		try (var api = new FakeOllama(VALID); var client = api.client(Duration.ofSeconds(2))) {
			api.doneReason = "length";
			assertInvalid(client);
		}
	}

	@Test
	@DisplayName("Ошибка HTTP преобразуется в безопасную ошибку доступности без исходного ответа")
	void handlesServerFailure() throws Exception {
		try (var api = new FakeOllama("секретный текст ответа"); var client = api.client(Duration.ofSeconds(2))) {
			api.status = 500;
			assertThatThrownBy(() -> client.parse("Суп"))
					.isInstanceOfSatisfying(FoodDraftException.class,
							exception -> assertThat(exception.reason()).isEqualTo(FoodDraftException.Reason.UNAVAILABLE))
					.hasMessageNotContaining("секретный");
		}
	}

	@Test
	@DisplayName("Ожидание ответа ограничено настройкой времени")
	void responseHasTimeout() throws Exception {
		try (var api = new FakeOllama(VALID); var client = api.client(Duration.ofMillis(300))) {
			api.block = true;
			assertThatThrownBy(() -> client.parse("Суп"))
					.isInstanceOfSatisfying(FoodDraftException.class,
							exception -> assertThat(exception.reason()).isEqualTo(FoodDraftException.Reason.UNAVAILABLE));
		}
	}

	private void assertInvalid(OllamaFoodDraftClient client) {
		assertThatThrownBy(() -> client.parse("Суп"))
				.isInstanceOfSatisfying(FoodDraftException.class,
						exception -> assertThat(exception.reason()).isEqualTo(FoodDraftException.Reason.INVALID_RESPONSE));
	}

	private static final class FakeOllama implements AutoCloseable {
		private final ObjectMapper mapper = new ObjectMapper();
		private final HttpServer server;
		private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		private final CountDownLatch release = new CountDownLatch(1);
		private volatile String request;
		private volatile String doneReason = "stop";
		private volatile int status = 200;
		private volatile boolean block;

		private FakeOllama(String content) throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(executor);
			server.createContext("/api/chat", exchange -> {
				try {
					request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
					if (block) release.await(3, TimeUnit.SECONDS);
					var bytes = mapper.writeValueAsBytes(Map.of("done", true, "done_reason", doneReason,
							"message", Map.of("role", "assistant", "content", content)));
					exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
					exchange.sendResponseHeaders(status, bytes.length);
					exchange.getResponseBody().write(bytes);
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				} finally {
					exchange.close();
				}
			});
			server.start();
		}

		private OllamaFoodDraftClient client(Duration timeout) {
			var properties = new FoodAssistantProperties();
			properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
			properties.setRequestTimeout(timeout);
			return new OllamaFoodDraftClient(properties, mapper);
		}

		@Override
		public void close() {
			release.countDown();
			server.stop(0);
			executor.shutdownNow();
		}
	}
}
