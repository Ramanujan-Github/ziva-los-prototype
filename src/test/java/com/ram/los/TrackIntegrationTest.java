package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.ram.los.entity.Track;
import com.ram.los.repository.TrackRepository;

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

    // ---------- R3: time limits, escalation, queue ----------

    @Autowired
    private TrackRepository trackRepo;

    @Test
    void overdueTracks_areFlaggedAndEscalated_andShowInTheQueue() throws Exception {
        int id = create("NIVARA", RAVI);
        toVerification(id, "NIVARA", 3);

        // Technical has a 5-day limit: open 6 days -> overdue, with the owner; 11 days -> manager
        int techId = (Integer) track(id, "NIVARA", "TECHNICAL").get("id");
        backdate(techId, 6);
        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[?(@.trackType=='TECHNICAL')].overdue", hasItem(true)))
           .andExpect(jsonPath("$[?(@.trackType=='TECHNICAL')].escalation", hasItem("OWNER")))
           .andExpect(jsonPath("$[?(@.trackType=='TECHNICAL')].waitingOn", hasItem("CREDIT")))
           .andExpect(jsonPath("$[?(@.trackType=='LEGAL')].overdue", hasItem(false)));

        backdate(techId, 11);
        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[?(@.trackType=='TECHNICAL')].escalation", hasItem("MANAGER")));

        // the queue: it's credit's turn (stage and tracks), not sales'
        mvc.perform(get("/applications/queue").with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[?(@.application.id==" + id + ")].myTurn", hasItem(true)))
           .andExpect(jsonPath("$[?(@.application.id==" + id + ")].overdueTracks", hasItem(1)))
           .andExpect(jsonPath("$[?(@.application.id==" + id + ")].maxDaysOverdue", hasItem(6)));
        mvc.perform(get("/applications/queue").with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[?(@.application.id==" + id + ")].myTurn", hasItem(false)));

        // once the request is raised, the valuation report is with ops: now it's ops' turn too
        step(id, "NIVARA", "TECHNICAL", "trigger", "CREDIT", Map.of(), true).andExpect(status().isOk());
        mvc.perform(get("/applications/queue").with(as("NIVARA", "OPS")))
           .andExpect(jsonPath("$[?(@.application.id==" + id + ")].myTurn", hasItem(true)));
    }

    private void backdate(int trackId, int days) {
        Track t = trackRepo.findById((long) trackId).orElseThrow();
        t.setStartedAt(LocalDateTime.now().minusDays(days).minusHours(1));
        trackRepo.save(t);
    }
}
