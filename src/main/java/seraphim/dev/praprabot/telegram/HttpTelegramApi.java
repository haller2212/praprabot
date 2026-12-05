package seraphim.dev.praprabot.telegram;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Реализация Bot API через long polling. Токен не попадает в тексты ошибок,
 * чтобы не утекать в логи.
 */
public class HttpTelegramApi implements TelegramApi, TelegramSender {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpTelegramApi(String apiBaseUrl, String botToken, ObjectMapper objectMapper, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);

        this.client = RestClient.builder()
                .baseUrl(apiBaseUrl + "/bot" + botToken)
                .requestFactory(requestFactory)
                .build();
        this.objectMapper = objectMapper;
    }

    @Override
    public List<TelegramUpdate> getUpdates(long offset, Duration timeout) {
        Map<String, Object> body = new HashMap<>();
        body.put("offset", offset);
        body.put("timeout", timeout.toSeconds());
        body.put("allowed_updates", List.of("message", "callback_query"));

        JsonNode response = call("getUpdates", body);
        List<TelegramUpdate> updates = new ArrayList<>();
        for (JsonNode node : response.path("result")) {
            try {
                updates.add(objectMapper.treeToValue(node, TelegramUpdate.class));
            } catch (JsonProcessingException e) {
                throw new TelegramApiException("Некорректный JSON update от Telegram");
            }
        }
        return updates;
    }

    @Override
    public void sendMessage(long chatId, String text, InlineKeyboardMarkup keyboard) {
        Map<String, Object> body = new HashMap<>();
        body.put("chat_id", chatId);
        body.put("text", text);
        if (keyboard != null) {
            body.put("reply_markup", keyboard);
        }
        call("sendMessage", body);
    }

    @Override
    public void answerCallbackQuery(String callbackQueryId, String text) {
        Map<String, Object> body = new HashMap<>();
        body.put("callback_query_id", callbackQueryId);
        if (text != null && !text.isBlank()) {
            body.put("text", text);
        }
        call("answerCallbackQuery", body);
    }

    @Override
    public void editMessageText(long chatId, long messageId, String text, InlineKeyboardMarkup keyboard) {
        Map<String, Object> body = new HashMap<>();
        body.put("chat_id", chatId);
        body.put("message_id", messageId);
        body.put("text", text);
        if (keyboard != null) {
            body.put("reply_markup", keyboard);
        }
        call("editMessageText", body);
    }

    private JsonNode call(String method, Map<String, Object> body) {
        try {
            JsonNode response = client.post()
                    .uri("/" + method)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            if (response == null || !response.path("ok").asBoolean(false)) {
                String description = response == null
                        ? "пустой ответ"
                        : response.path("description").asText("неизвестная ошибка");
                throw new TelegramApiException(method + ": " + description);
            }
            return response;
        } catch (RestClientResponseException e) {
            throw new TelegramApiException(method + ": HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new TelegramApiException(method + ": Telegram недоступен");
        }
    }
}
