package com.smartcross.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Document(collection = "notificationsubscriptions")
public class NotificationSubscription {
    @Id
    public String id;

    @Indexed(unique = true)
    public String clientId;
    public List<Integer> phatakNumbers = new ArrayList<>();
    public int warningMinutes = 10;
    public Map<String, Boolean> channels = new HashMap<>(Map.of("browser", true, "audio", true));
    public String userAgent = "";
    public Instant lastSeenAt = Instant.now();
    public Instant createdAt = Instant.now();

    public NotificationSubscription() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }

    public List<Integer> getPhatakNumbers() { return phatakNumbers; }
    public void setPhatakNumbers(List<Integer> phatakNumbers) { this.phatakNumbers = phatakNumbers; }

    public int getWarningMinutes() { return warningMinutes; }
    public void setWarningMinutes(int warningMinutes) { this.warningMinutes = warningMinutes; }

    public Map<String, Boolean> getChannels() { return channels; }
    public void setChannels(Map<String, Boolean> channels) { this.channels = channels; }

    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }

    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
