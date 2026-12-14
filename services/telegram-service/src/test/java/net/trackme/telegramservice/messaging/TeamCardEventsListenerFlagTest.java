package net.trackme.telegramservice.messaging;

import static org.mockito.Mockito.verifyNoInteractions;

import net.trackme.telegramservice.configuration.AppProperties;
import net.trackme.telegramservice.services.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TeamCardEventsListenerFlagTest {

    @Mock
    private NotificationService notificationService;

    @Test
    void trackerMessagesDisabled_skipsNotHappenedMessage() {
        var properties = new AppProperties();
        properties.getNotifications().setTrackerMessagesEnabled(false);
        var listener = new TeamCardEventsListener(notificationService, properties);
        var event = new MeetingNotHappenedEvent(
                "tracker", "Team", "Stream", "link", "Tracker");

        listener.onMeetingNotHappenedEvent(new ConsumerRecord<>(
                "meeting-not-happened", 0, 0L, "key", event));

        verifyNoInteractions(notificationService);
    }
}
