package edu.comp301.ev.station;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class StationServiceIntegrationTest {
    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    void listStations_returnsSeededStations() throws Exception {
        mockMvc.perform(get("/api/stations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void listStations_filtersByLocationAndConnector() throws Exception {
        mockMvc.perform(get("/api/stations")
                        .param("location", "Levent")
                        .param("connectorType", "CCS")
                        .param("available", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].name").value("Levent Hotel Charging Station"));
    }

    @Test
    void listStations_rejectsInvalidFilter() throws Exception {
        mockMvc.perform(get("/api/stations").param("connectorType", "INVALID"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void getStation_returns404WhenMissing() throws Exception {
        mockMvc.perform(get("/api/stations/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void internalPoint_requiresValidServiceKey() throws Exception {
        mockMvc.perform(get("/internal/charging-points/101"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/charging-points/101")
                        .header("X-Service-Key", "dev-station-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(101))
                .andExpect(jsonPath("$.connectorType").value("TYPE_2"))
                .andExpect(jsonPath("$.available").value(true));
    }
}
