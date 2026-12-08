package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

class IntegrationApiTest extends ApiTestSupport {

    @Test
    void panVerification_isRequiredBeforeLeavingLead_andANameMismatchFails() throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", "ABCDE1234Z"));      // demo PAN: someone else's

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("Run PAN verification first")));

        runIntegration(id, "NIVARA", "SALES", "PAN_VERIFY")
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.lastStatus").value("FAILED"))
           .andExpect(jsonPath("$.lastSummary", containsString("RAJESH KUMAR VERMA")));

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("did not pass")));

        // correct the PAN, check again, move on
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", "ABCDE1234F"));
        runIntegration(id, "NIVARA", "SALES", "PAN_VERIFY")
           .andExpect(jsonPath("$.lastStatus").value("SUCCESS"))
           .andExpect(jsonPath("$.lastResponse.nameMatchPercent").value(100))
           .andExpect(jsonPath("$.calls").value(2));
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.currentStage").value("LOGIN_FEE"));

        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[*].action", hasItem("INTEGRATION_CALL")));
    }

    @Test
    void bureauPull_replacesTheDeclaredScore_andItsScoreDrivesTheRules() throws Exception {
        int id = create("NIVARA", RAVI);                                           // declared CIBIL 720, salaried
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", RISKY_PAN));
        move(id, "NIVARA", "SALES", 2);                                            // -> APPLICATION

        runIntegration(id, "NIVARA", "SALES", "BUREAU_PULL")
           .andExpect(jsonPath("$.lastStatus").value("SUCCESS"))
           .andExpect(jsonPath("$.lastResponse.score").value(600));

        mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.cibilScore").value(600));

        // the low bureau score now triggers credit verification through the rule engine
        toVerification(id, "NIVARA", 1);
        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[?(@.trackType=='CREDIT_VERIF')].triggeredBy",
                   hasItem(containsString("cibilScore LT 650"))));
    }

    @Test
    void integrations_respectRoleAndStage_andClientsWithoutThemAreUnaffected() throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of());

        runIntegration(id, "NIVARA", "OPS", "PAN_VERIFY").andExpect(status().isForbidden());
        runIntegration(id, "NIVARA", "SALES", "BUREAU_PULL").andExpect(status().isConflict());  // from Application

        int varth = create("VARTH", RAVI);
        mvc.perform(get("/applications/{id}/integrations", varth).with(as("VARTH", "SALES")))
           .andExpect(jsonPath("$", hasSize(0)));
        runIntegration(varth, "VARTH", "SALES", "PAN_VERIFY").andExpect(status().isNotFound());
    }

    @Test
    void pennyDrop_needsTheAccount_andCatchesAMissingAccount() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 2);                                            // -> APPLICATION

        runIntegration(id, "NIVARA", "SALES", "PENNY_DROP")
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.detail", containsString("bank account number")));

        saveApplicationDraft(id, "123456780000");                                  // demo: account not found
        runIntegration(id, "NIVARA", "SALES", "PENNY_DROP")
           .andExpect(jsonPath("$.lastStatus").value("FAILED"))
           .andExpect(jsonPath("$.lastSummary", containsString("not found")));

        saveApplicationDraft(id, "123456781234");
        runIntegration(id, "NIVARA", "SALES", "PENNY_DROP")
           .andExpect(jsonPath("$.lastStatus").value("SUCCESS"))
           .andExpect(jsonPath("$.lastResponse.holderName").value("RAVI KUMAR"));
    }

    @Test
    void accountAggregator_resultsAppearInTheCam() throws Exception {
        int id = create("NIVARA", RAVI);
        toVerification(id, "NIVARA", 3);
        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);                                           // -> CAM

        runIntegration(id, "NIVARA", "CREDIT", "ACCOUNT_AGGREGATOR")
           .andExpect(jsonPath("$.lastStatus").value("SUCCESS"));

        String res = mvc.perform(get("/applications/{id}/forms", id).with(as("NIVARA", "CREDIT")))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> cam = JsonPath.read(res, "$[?(@.key=='cam')].data");
        Map<String, Object> data = cam.get(0);
        assertNotNull(data.get("bankAvgCredit"));                                  // from the bank statements
        assertNotNull(data.get("bureauScore"));                                    // from the bureau pull
        assertEquals("DETECTED", data.get("bankSalaryCredits"));
    }

    private void saveApplicationDraft(int id, String account) throws Exception {
        mvc.perform(put("/applications/{id}/forms/application", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "data", Map.of("accountNumber", account, "ifsc", "HDFC0001234"),
                                "submit", false))))
           .andExpect(status().isOk());
    }
}
