package com.smartcross;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SmartCrossIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    public void testHealthEndpoint() {
        ResponseEntity<Map> res = restTemplate.getForEntity("/api/health", Map.class);
        assertTrue(res.getStatusCode() == HttpStatus.OK || res.getStatusCode() == HttpStatus.SERVICE_UNAVAILABLE);
        Map body = res.getBody();
        assertNotNull(body);
        assertEquals("smartcross-backend", body.get("service"));
        assertEquals("2.0.0", body.get("version"));
    }

    @Test
    public void testCorridorEndpoint() {
        ResponseEntity<Map> res = restTemplate.getForEntity("/api/corridor", Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        Map body = res.getBody();
        assertNotNull(body);
        assertTrue((Boolean) body.get("success"));

        Map data = (Map) body.get("data");
        assertNotNull(data);
        assertNotNull(data.get("stations"));
        assertNotNull(data.get("crossings"));
        List crossings = (List) data.get("crossings");
        assertEquals(4, crossings.size(), "Should return the 4 monitored corridor crossings");
    }

    @Test
    public void testStateEndpoint() {
        ResponseEntity<Map> res = restTemplate.getForEntity("/api/state", Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        Map body = res.getBody();
        assertNotNull(body);
        assertTrue((Boolean) body.get("success"));

        Map data = (Map) body.get("data");
        assertNotNull(data);
        assertNotNull(data.get("crossings"));
        assertNotNull(data.get("trains"));
    }

    @Test
    public void testPhataksEndpoint() {
        ResponseEntity<Map> res = restTemplate.getForEntity("/api/phataks", Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        Map body = res.getBody();
        assertNotNull(body);
        assertTrue((Boolean) body.get("success"));

        List data = (List) body.get("data");
        assertEquals(4, data.size());
    }

    @Test
    public void testSettingsEndpoint() {
        ResponseEntity<Map> res = restTemplate.getForEntity("/api/settings", Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        Map body = res.getBody();
        assertNotNull(body);
        assertTrue((Boolean) body.get("success"));

        Map data = (Map) body.get("data");
        assertNotNull(data.get("thresholds"));
        assertNotNull(data.get("monitoredTrains"));
    }

    @Test
    public void testSimulationStatusEndpoint() {
        ResponseEntity<Map> res = restTemplate.getForEntity("/api/simulation/status", Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        Map body = res.getBody();
        assertNotNull(body);
        assertTrue((Boolean) body.get("success"));
    }
}
