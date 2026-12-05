package seraphim.dev.praprabot.telegram;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.notification.OutboxService;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TelegramPollerTest {

    @Mock
    private TelegramApi api;
    @Mock
    private TelegramUpdateHandler handler;
    @Mock
    private ProcessedUpdateRepository processedUpdates;
    @Mock
    private OutboxService outboxService;

    @Test
    void restoresOffsetFromDatabaseAndAdvancesIt() {
        TelegramProperties properties = new TelegramProperties();
        properties.setPollTimeout(Duration.ofSeconds(1));
        TelegramPoller poller = new TelegramPoller(api, handler, processedUpdates, properties, outboxService);

        when(processedUpdates.findMaxUpdateId()).thenReturn(Optional.of(41L));
        when(api.getUpdates(42L, properties.getPollTimeout()))
                .thenReturn(List.of(new TelegramUpdate(42L, null, null)));
        when(api.getUpdates(43L, properties.getPollTimeout())).thenReturn(List.of());

        poller.poll();
        poller.poll();

        verify(handler).handle(any(TelegramUpdate.class));
        verify(api).getUpdates(43L, properties.getPollTimeout());
        verify(outboxService, times(1)).dispatchDue();
    }
}
