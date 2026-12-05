package seraphim.dev.praprabot.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Тексты интерфейса и уведомлений. Все строки — в messages.properties.
 */
@Service
@RequiredArgsConstructor
public class MessageService {

    private static final Locale RU = Locale.forLanguageTag("ru");

    private final MessageSource messageSource;

    public String get(String key, Object... args) {
        return messageSource.getMessage(key, args, key, RU);
    }
}
