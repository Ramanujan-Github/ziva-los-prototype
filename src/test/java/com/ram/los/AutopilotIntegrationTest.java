package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

/** Files move on by themselves when a stage is complete, and stop where a person is needed. */
@TestPropertySource(properties = "los.autopilot.enabled=true")
class AutopilotIntegrationTest extends ApiTestSupport {

    private String stage(int id) throws Exception {
        return JsonPath.read(mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "SALES")))
                .andReturn().getResponse().getContentAsString(), "$.currentStage");
    }

    private ResultActions next(int id) throws Exception {
        return mvc.perform(get("/applications/{id}/next", id).with(as("NIVARA", "SALES"))).andExpect(status().isOk());
    }

    private void toCam(int id) throws Exception {
        completeOpenForm(id, "NIVARA", "SALES", Map.of());                          // lead
        completeOpenForm(id, "NIVARA", "SALES", Map.of());                          // login fee
        completeOpenForm(id, "NIVARA", "SALES", Map.of());                          // application
        runIntegration(id, "NIVARA", "SALES", "BUREAU_PULL").andExpect(status().isOk());
        checkCoApplicants(id, "NIVARA", "SALES");
        uploadAll(id, "NIVARA");
        verifyAll(id, "NIVARA");
    }

    @Test
    void aCleanFile_reachesApproval_withoutAnyoneMovingIt() throws Exception {
        int id = create("NIVARA", RAVI);
        next(id).andExpect(jsonPath("$.blockers.length()").value(1));               // the form, not the automatic PAN check
        completeOpenForm(id, "NIVARA", "SALES", Map.of());
        assertEquals("LOGIN_FEE", stage(id));                                       // the PAN check ran by itself
        completeOpenForm(id, "NIVARA", "SALES", Map.of());
        assertEquals("APPLICATION", stage(id));

        completeOpenForm(id, "NIVARA", "SALES", Map.of());                          // needs the customer's consent
        assertEquals("APPLICATION", stage(id));
        next(id).andExpect(jsonPath("$.automatic").value(true))
                .andExpect(jsonPath("$.blockers", hasItem(containsString("Credit bureau"))));
        runIntegration(id, "NIVARA", "SALES", "BUREAU_PULL");
        assertEquals("DOC_COLLECTION", stage(id));

        checkCoApplicants(id, "NIVARA", "SALES");
        uploadAll(id, "NIVARA");
        assertEquals("DOC_VERIFICATION", stage(id));
        verifyAll(id, "NIVARA");
        assertEquals("CAM", stage(id));

        runIntegration(id, "NIVARA", "CREDIT", "ACCOUNT_AGGREGATOR");
        completeOpenForm(id, "NIVARA", "CREDIT", Map.of());
        assertEquals("CREDIT_APPROVAL", stage(id));
        next(id).andExpect(jsonPath("$.automatic").value(false));

        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[?(@.action=='MOVE')].actedBy", hasItem(containsString("autopilot"))));
    }

    @Test
    void approvalAndDisbursal_stayWithAPerson() throws Exception {
        int id = create("NIVARA", RAVI);
        toCam(id);
        runIntegration(id, "NIVARA", "CREDIT", "ACCOUNT_AGGREGATOR");
        completeOpenForm(id, "NIVARA", "CREDIT", Map.of());
        completeOpenForm(id, "NIVARA", "APPROVER", Map.of("sanctionedAmount", 1000000));
        assertEquals("CREDIT_APPROVAL", stage(id));
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "APPROVER"))).andExpect(status().isOk());
        clearAllTracks(id, "NIVARA");
        assertEquals("SANCTION", stage(id));
    }

    @Test
    void aFailedCheck_stopsTheFile_andFixingItMovesItOn() throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", "AUTPA1234Z"));       // someone else's PAN
        assertEquals("LEAD", stage(id));
        next(id).andExpect(jsonPath("$.blockers", hasItem(containsString("did not pass"))));

        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", "AUTPA1234F"));
        assertEquals("LOGIN_FEE", stage(id));
    }

    @Test
    void aSentBackFile_isNotRushedThroughOnOldAnswers() throws Exception {
        int id = create("NIVARA", RAVI);
        toCam(id);
        assertEquals("CAM", stage(id));
        mvc.perform(post("/applications/{id}/send-back", id).with(as("NIVARA", "CREDIT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"toStage\":\"LEAD\",\"reason\":\"Wrong city\",\"category\":\"DATA_ENTRY_ERROR\"}"))
           .andExpect(status().isOk());
        assertEquals("LEAD", stage(id));
        next(id).andExpect(jsonPath("$.blockers", hasItem(containsString("sent back"))));

        completeOpenForm(id, "NIVARA", "SALES", Map.of("propertyCity", "Salem"));
        assertEquals("LOGIN_FEE", stage(id));                                       // stops: must be confirmed again
        next(id).andExpect(jsonPath("$.blockers", not(empty())));
    }
}
