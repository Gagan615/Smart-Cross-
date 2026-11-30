package com.smartcross.railradar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcross.model.AuditLog;
import com.smartcross.repository.InMemoryStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RailRadarClient {

    @Value("${smartcross.railradar.api-key:}")
    private String apiKey;

    @Value("${smartcross.railradar.base-url:https://api.railradar.in}")
    private String baseUrl;

    @Value("${smartcross.railradar.timeout-ms:10000}")
    private int timeoutMs;

    @Value("${smartcross.railradar.max-retries:2}")
    private int maxRetries;

    @Value("${smartcross.railradar.monthly-quota:1000}")
    private int monthlyQuota;

    @Value("${smartcross.railradar.per-minute-limit:10}")
    private int perMinuteLimit;

    @Value("${smartcross.railradar.quota-reserve-percent:5}")
    private int quotaReservePercent;

    @Value("${smartcross.railradar.billing-day:1}")
    private int billingDay;

    private final InMemoryStore store;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private final List<Long> recentCalls = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<ApiResponse>> inFlight = new ConcurrentHashMap<>();

    private volatile long cooldownUntil = 0;
    private volatile Instant authFailedAt = null;

    private volatile Instant periodStart;
    private volatile int callsThisPeriod = 0;
    private volatile int callsToday = 0;
    private volatile String today = LocalDate.now().toString();
    private volatile Integer remainingMonthFromHeader = null;
    private volatile Integer limitMonthFromHeader = null;
    private volatile Integer remainingMinuteFromHeader = null;
    private volatile Integer lastStatus = null;
    private volatile String lastError = null;
    private volatile Instant lastSuccessAt = null;
    private volatile Instant lastCallAt = null;
    private volatile int consecutiveFailures = 0;

    public static class CacheEntry {
        public long expires;
        public ApiResponse result;

        public CacheEntry(long expires, ApiResponse result) {
            this.expires = expires;
            this.result = result;
        }
    }

    public static class ApiResponse {
        public boolean ok;
        public JsonNode data;
        public int status;
        public String errorCode;
        public boolean fromCache;

        public ApiResponse(boolean ok, JsonNode data, int status, String errorCode, boolean fromCache) {
            this.ok = ok;
            this.data = data;
            this.status = status;
            this.errorCode = errorCode;
            this.fromCache = fromCache;
        }
    }

    public RailRadarClient(InMemoryStore store) {
        this.store = store;
    }

    @PostConstruct
    public void init() {
        this.periodStart = calculateBillingPeriodStart(LocalDate.now());
        restoreUsage();
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank() && !apiKey.contains("change-me") && !apiKey.contains("YOUR_");
    }

    private Instant calculateBillingPeriodStart(LocalDate now) {
        int day = Math.min(Math.max(1, billingDay), 28);
        LocalDate d = LocalDate.of(now.getYear(), now.getMonth(), day);
        if (d.isAfter(now)) d = d.minusMonths(1);
        return d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
    }

    public synchronized void restoreUsage() {
        try {
            Instant ps = calculateBillingPeriodStart(LocalDate.now());
            Instant sod = LocalDate.now().atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
            long period = store.countAuditLogs("EXTERNAL_API", ps, null);
            long tod = store.countAuditLogs("EXTERNAL_API", sod, null);
            this.periodStart = ps;
            this.callsThisPeriod = (int) period;
            this.callsToday = (int) tod;
        } catch (Exception ignored) {}
    }

    private synchronized void rollCounters() {
        Instant ps = calculateBillingPeriodStart(LocalDate.now());
        if (!ps.equals(this.periodStart)) {
            this.periodStart = ps;
            this.callsThisPeriod = 0;
            this.remainingMonthFromHeader = null;
        }
        String td = LocalDate.now().toString();
        if (!td.equals(this.today)) {
            this.today = td;
            this.callsToday = 0;
        }
        long cutoff = System.currentTimeMillis() - 60000L;
        recentCalls.removeIf(t -> t < cutoff);
    }

    public int remainingQuota() {
        rollCounters();
        int local = Math.max(0, monthlyQuota - callsThisPeriod);
        if (remainingMonthFromHeader != null) return Math.min(local, remainingMonthFromHeader);
        return local;
    }

    public int dailyBudget() {
        rollCounters();
        LocalDate now = LocalDate.now();
        YearMonth ym = YearMonth.from(now);
        int daysInMonth = ym.lengthOfMonth();
        int remainingDays = Math.max(1, daysInMonth - now.getDayOfMonth() + 1);
        int usable = Math.max(0, (int) (monthlyQuota * (1.0 - quotaReservePercent / 100.0)) - callsThisPeriod);
        return Math.max(5, (int) Math.floor((double) usable / remainingDays));
    }

    public static class GateResult {
        public boolean ok;
        public String reason;
        public GateResult(boolean ok, String reason) {
            this.ok = ok;
            this.reason = reason;
        }
    }

    public synchronized GateResult canCallNow() {
        if (!isConfigured()) return new GateResult(false, "NOT_CONFIGURED");
        if (authFailedAt != null) return new GateResult(false, "AUTH_FAILED");
        if (System.currentTimeMillis() < cooldownUntil) return new GateResult(false, "COOLDOWN");
        if (remainingQuota() <= 0) return new GateResult(false, "QUOTA_EXHAUSTED");
        rollCounters();
        if (recentCalls.size() >= perMinuteLimit) return new GateResult(false, "PER_MINUTE_LIMIT");
        return new GateResult(true, null);
    }

    public static class Status {
        public boolean configured;
        public int remainingQuota;
        public int monthlyQuota;
        public int callsThisPeriod;
        public int callsToday;
        public int dailyBudget;
        public Instant lastSuccessAt;
        public String lastError;
        public boolean authFailed;
        public Instant cooldownUntil;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("configured", configured);
            map.put("remainingQuota", remainingQuota);
            map.put("monthlyQuota", monthlyQuota);
            map.put("callsThisPeriod", callsThisPeriod);
            map.put("callsToday", callsToday);
            map.put("dailyBudget", dailyBudget);
            map.put("lastSuccessAt", lastSuccessAt);
            map.put("lastError", lastError);
            map.put("authFailed", authFailed);
            map.put("cooldownUntil", cooldownUntil);
            return map;
        }
    }

    public Status status() {
        rollCounters();
        Status s = new Status();
        s.configured = isConfigured();
        s.remainingQuota = remainingQuota();
        s.monthlyQuota = monthlyQuota;
        s.callsThisPeriod = callsThisPeriod;
        s.callsToday = callsToday;
        s.dailyBudget = dailyBudget();
        s.lastSuccessAt = lastSuccessAt;
        s.lastError = lastError;
        s.authFailed = authFailedAt != null;
        s.cooldownUntil = cooldownUntil > System.currentTimeMillis() ? Instant.ofEpochMilli(cooldownUntil) : null;
        return s;
    }

    public ApiResponse get(String path, long cacheTtlMs, String trainNumber, String purpose) {
        if (!isConfigured()) {
            return new ApiResponse(false, null, 0, "API_KEY_NOT_CONFIGURED", false);
        }

        CacheEntry cached = cache.get(path);
        if (cached != null && cached.expires > System.currentTimeMillis()) {
            return new ApiResponse(cached.result.ok, cached.result.data, cached.result.status, cached.result.errorCode, true);
        }

        CompletableFuture<ApiResponse> future = inFlight.computeIfAbsent(path, p -> CompletableFuture.supplyAsync(() -> executeGet(p, cacheTtlMs, trainNumber, purpose)));
        try {
            ApiResponse res = future.join();
            inFlight.remove(path);
            return res;
        } catch (Exception e) {
            inFlight.remove(path);
            return new ApiResponse(false, null, 0, e.getMessage(), false);
        }
    }

    private ApiResponse executeGet(String path, long cacheTtlMs, String trainNumber, String purpose) {
        long now = System.currentTimeMillis();
        if (cooldownUntil > now) {
            return new ApiResponse(false, null, 429, "COOLDOWN_ACTIVE", false);
        }

        rollCounters();
        if (recentCalls.size() >= perMinuteLimit) {
            return new ApiResponse(false, null, 429, "LOCAL_PER_MINUTE_LIMIT_EXCEEDED", false);
        }
        if (remainingQuota() <= 0) {
            return new ApiResponse(false, null, 429, "MONTHLY_QUOTA_EXHAUSTED", false);
        }

        String url = baseUrl + path;
        long start = System.currentTimeMillis();

        int attempt = 0;
        int maxAttempts = 1 + maxRetries;
        HttpResponse<String> response = null;
        String lastErr = null;

        while (attempt < maxAttempts) {
            attempt++;
            recentCalls.add(System.currentTimeMillis());
            callsThisPeriod++;
            callsToday++;

            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .GET()
                    .build();

                response = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                lastStatus = status;
                lastCallAt = Instant.now();

                // Rate limit headers
                response.headers().firstValue("x-ratelimit-remaining-month").ifPresent(v -> {
                    try { remainingMonthFromHeader = Integer.parseInt(v); } catch (Exception ignored) {}
                });

                if (status == 401 || status == 403) {
                    authFailedAt = Instant.now();
                    lastError = "AUTH_FAILED:" + status;
                    recordAudit(trainNumber, path, status, false, lastError, System.currentTimeMillis() - start, purpose);
                    return new ApiResponse(false, null, status, "AUTH_FAILED", false);
                }

                if (status == 429) {
                    cooldownUntil = System.currentTimeMillis() + 60000L;
                    lastError = "UPSTREAM_RATE_LIMITED";
                    recordAudit(trainNumber, path, status, false, lastError, System.currentTimeMillis() - start, purpose);
                    return new ApiResponse(false, null, status, "RATE_LIMITED", false);
                }

                if (status >= 200 && status < 300) {
                    JsonNode json = mapper.readTree(response.body());
                    lastSuccessAt = Instant.now();
                    lastError = null;
                    consecutiveFailures = 0;
                    recordAudit(trainNumber, path, status, true, null, System.currentTimeMillis() - start, purpose);

                    ApiResponse apiRes = new ApiResponse(true, json, status, null, false);
                    if (cacheTtlMs > 0) {
                        cache.put(path, new CacheEntry(System.currentTimeMillis() + cacheTtlMs, apiRes));
                    }
                    return apiRes;
                }

                lastErr = "HTTP_" + status;
            } catch (Exception e) {
                lastErr = e.getClass().getSimpleName() + ":" + e.getMessage();
            }

            if (attempt < maxAttempts) {
                try { Thread.sleep((long) Math.pow(2, attempt) * 200L); } catch (Exception ignored) {}
            }
        }

        consecutiveFailures++;
        this.lastError = lastErr;
        recordAudit(trainNumber, path, response != null ? response.statusCode() : 0, false, lastErr, System.currentTimeMillis() - start, purpose);
        return new ApiResponse(false, null, response != null ? response.statusCode() : 0, lastErr, false);
    }

    private void recordAudit(String trainNumber, String path, int status, boolean success, String errorCode, long latency, String purpose) {
        AuditLog l = new AuditLog();
        l.setCategory("EXTERNAL_API");
        l.setAction("GET " + path);
        l.setEndpoint(path);
        l.setTrainNumber(trainNumber);
        l.setHttpStatus(status);
        l.setSuccess(success);
        l.setErrorCode(errorCode);
        l.setLatencyMs(latency);
        l.setActor("SYSTEM");
        l.setDetails(Map.of("purpose", purpose != null ? purpose : "GENERAL"));
        store.saveAuditLog(l);
    }
}
