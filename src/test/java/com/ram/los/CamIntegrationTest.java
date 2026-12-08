package com.ram.los;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

class CamIntegrationTest extends ApiTestSupport {

    @Test
    void cam_showsCalculatedEligibility_andEarlierResults() throws Exception {
        int id = toCam(create("NIVARA", RAVI));
        Map<String, Object> data = camData(id);

        // calculated by the server from the application (loan 20L, property 30L, ROI 11.5%)
        assertNotNull(data.get("emi"));
        assertNotNull(data.get("eligibleAmount"));
        assertEquals(66.67, ((Number) data.get("ltvPercent")).doubleValue(), 0.001);
        assertEquals(11.5, ((Number) data.get("roi")).doubleValue(), 0.001);

        // carried over from earlier stages
        assertEquals("PAID", data.get("loginFeeStatus"));
        assertEquals(2000000, ((Number) data.get("recommendedAmount")).intValue());
    }

    @Test
    void readonlyValues_comeFromTheServer_notTheUser() throws Exception {
        int id = toCam(create("NIVARA", RAVI));

        completeOpenForm(id, "NIVARA", "CREDIT", Map.of("eligibleAmount", 99999999, "ltvPercent", 1));

        Map<String, Object> data = camData(id);
        assertNotEquals(99999999, ((Number) data.get("eligibleAmount")).intValue());
        assertEquals(66.67, ((Number) data.get("ltvPercent")).doubleValue(), 0.001);
    }

    @Test
    void politicallyExposedPerson_needsDetails() throws Exception {
        int id = toCam(create("NIVARA", RAVI));

        Map<String, Object> data = filled(camForm(id), Map.of("politicallyExposed", "YES"));
        data.remove("politicalDetails");

        submitCam(id, data)
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.politicalDetails").value("Required"));
    }

    @Test
    void dedupe_findsOtherFilesWithTheSamePan_andNeedsAnExplanation() throws Exception {
        int first = create("NIVARA", RAVI);
        completeOpenForm(first, "NIVARA", "SALES", Map.of("pan", "DEDUP1234Q"));

        int second = create("NIVARA", RAVI);
        completeOpenForm(second, "NIVARA", "SALES", Map.of("pan", "DEDUP1234Q"));
        toCam(second);

        Map<String, Object> data = camData(second);
        assertEquals(1, ((Number) data.get("dedupeMatches")).intValue());
        assertEquals("#" + first, data.get("dedupeIds"));

        Map<String, Object> submitted = filled(camForm(second), Map.of());
        submitted.remove("dedupeRemarks");
        submitCam(second, submitted)
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.dedupeRemarks").value("Required"));
    }

    // ---------- helpers ----------

    /** Takes a Nivara file from Lead to the CAM stage. */
    private int toCam(int id) throws Exception {
        toVerification(id, "NIVARA", 3);
        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);
        return id;
    }

    private Map<String, Object> camForm(int id) throws Exception {
        String res = mvc.perform(get("/applications/{id}/forms", id).with(as("NIVARA", "CREDIT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(res, "$[?(@.key=='cam')]");
        return found.get(0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> camData(int id) throws Exception {
        return (Map<String, Object>) camForm(id).get("data");
    }

    private ResultActions submitCam(int id, Map<String, Object> data) throws Exception {
        return mvc.perform(put("/applications/{id}/forms/cam", id).with(as("NIVARA", "CREDIT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("data", data, "submit", true))));
    }
}
