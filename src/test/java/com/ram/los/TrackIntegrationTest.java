package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TrackIntegrationTest extends ApiTestSupport {

    @Test
    void technicalTrack_runsTriggerReportApproval_andTheValuationFeedsLtv() throws Exception {
        int id = create("NIVARA", RAVI);
        toVerification(id, "NIVARA", 3);                                   // tracks start here

        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[?(@.trackType=='TECHNICAL')].hasFlow", hasItem(true)))
           .andExpect(jsonPath("$[?(@.trackType=='TECHNICAL')].currentStep", hasItem("trigger")));

        // each step belongs to one role, and only the open step can be filled
        step(id, "NIVARA", "TECHNICAL", "trigger", "OPS", Map.of(), true)
           .andExpect(status().isForbidden());
        step(id, "NIVARA", "TECHNICAL", "approval", "CREDIT", Map.of(), true)
           .andExpect(status().isConflict());

        step(id, "NIVARA", "TECHNICAL", "trigger", "CREDIT", Map.of(), true)
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.currentStep").value("report"));

        step(id, "NIVARA", "TECHNICAL", "report", "OPS",
                Map.of("marketValue", 2500000, "distressValue", 2000000), true)
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.currentStep").value("approval"))
           .andExpect(jsonPath("$.steps[2].data.approvedValue").value(2500000));   // pre-filled from the report

        step(id, "NIVARA", "TECHNICAL", "approval", "CREDIT", Map.of("decision", "APPROVED"), true)
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("CLEARED"));

        // the approved valuation replaces the declared value, so LTV now uses it
        mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$.propertyValue").value(2500000.0));
        mvc.perform(get("/applications/{id}/credit", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$.ltv").value(0.8));                         // 20,00,000 / 25,00,000

        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[?(@.action=='TRACK_CLEARED')].reason",
                   hasItem(containsString("propertyValue: 3000000.00 -> 2500000.00"))))
           .andExpect(jsonPath("$[?(@.action=='TRACK_STEP_SUBMITTED')].reason",
                   hasItems("TECHNICAL: Valuation request", "TECHNICAL: Valuation report")));
    }

    @Test
    void rejectedTrack_fails_cantBeClearedByHand_andCanBeReopened() throws Exception {
        int id = create("NIVARA", RAVI);
        toVerification(id, "NIVARA", 3);

        step(id, "NIVARA", "LEGAL", "trigger", "CREDIT", Map.of(), true).andExpect(status().isOk());
        step(id, "NIVARA", "LEGAL", "opinion", "OPS", Map.of("opinion", "NEGATIVE"), true).andExpect(status().isOk());
        step(id, "NIVARA", "LEGAL", "approval", "CREDIT", Map.of("decision", "REJECTED"), true)
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("FAILED"));

        int legalId = (Integer) track(id, "NIVARA", "LEGAL").get("id");

        // a track with steps can't be cleared by hand
        mvc.perform(patch("/tracks/{t}", legalId).param("status", "CLEARED").with(as("NIVARA", "CREDIT")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("through its steps")));

        // reopening is for CREDIT, and needs a reason
        mvc.perform(post("/tracks/{t}/reopen", legalId).with(as("NIVARA", "OPS"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"New documents\"}"))
           .andExpect(status().isForbidden());
        mvc.perform(post("/tracks/{t}/reopen", legalId).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}"))
           .andExpect(status().isBadRequest());

        mvc.perform(post("/tracks/{t}/reopen", legalId).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Fresh title documents received\"}"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("PENDING"))
           .andExpect(jsonPath("$.currentStep").value("trigger"))
           .andExpect(jsonPath("$.steps[*].status", everyItem(is("DRAFT"))));   // values kept, must be re-submitted

        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[*].action", hasItems("TRACK_FAILED", "TRACK_REOPENED")));
    }

    @Test
    void creditVerification_subChecksDependOnTheApplicant() throws Exception {
        int id = create("NIVARA", RISKY);                                   // self-employed
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", RISKY_PAN));   // bureau returns CIBIL 600
        toVerification(id, "NIVARA", 3);

        step(id, "NIVARA", "CREDIT_VERIF", "trigger", "CREDIT", Map.of(), true).andExpect(status().isOk());
        int cvId = (Integer) track(id, "NIVARA", "CREDIT_VERIF").get("id");

        mvc.perform(put("/tracks/{t}/steps/report", cvId).with(as("NIVARA", "OPS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":{},\"submit\":true}"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.residenceResult").value("Required"))    // NRV: always
           .andExpect(jsonPath("$.errors.businessResult").value("Required"))     // CVB: self-employed
           .andExpect(jsonPath("$.errors.pdResult").value("Required"))           // PD: CIBIL below 700
           .andExpect(jsonPath("$.errors.employmentResult").doesNotExist());     // CVR: salaried only
    }

    @Test
    void clientsWithoutFlows_clearTracksByHand() throws Exception {
        int id = create("VARTH", RAVI);
        toVerification(id, "VARTH", 1);

        mvc.perform(get("/applications/{id}/tracks", id).with(as("VARTH", "CREDIT")))
           .andExpect(jsonPath("$[*].hasFlow", everyItem(is(false))));

        int trackId = trackIds(id, "VARTH").get(0);
        mvc.perform(patch("/tracks/{t}", trackId).param("status", "CLEARED").with(as("VARTH", "CREDIT")))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("CLEARED"));

        // another client's track is invisible
        mvc.perform(patch("/tracks/{t}", trackId).param("status", "FAILED").with(as("NIVARA", "CREDIT")))
           .andExpect(status().isNotFound());
        mvc.perform(get("/applications/{id}/history", id).with(as("VARTH", "CREDIT")))
           .andExpect(jsonPath("$[*].action", hasItem("TRACK_CLEARED")));
    }
}
