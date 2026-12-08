package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

class ApprovalIntegrationTest extends ApiTestSupport {

    @Test
    void camAuthor_cannotApproveIt_aSecondPersonMust() throws Exception {
        int id = toApproval(Map.of());

        // nivara.credit wrote the CAM: the form is locked for them, with the reason
        Map<String, Object> form = approvalForm(id, "CREDIT");
        assertFalse((Boolean) form.get("editable"));
        assertTrue(form.get("note").toString().startsWith("Maker-checker"));

        submit(id, "CREDIT", filled(form, Map.of()))
           .andExpect(status().isForbidden())
           .andExpect(jsonPath("$.detail", containsString("Maker-checker")));

        // nivara.approver approves; the sanctioned terms become the loan terms
        completeOpenForm(id, "NIVARA", "APPROVER", Map.of("sanctionedAmount", 1800000));
        move(id, "NIVARA", "APPROVER", 1);

        mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "APPROVER")))
           .andExpect(jsonPath("$.currentStage").value("SANCTION"))
           .andExpect(jsonPath("$.loanAmount").value(1800000.0));
    }

    @Test
    void sanctionAboveTheApproversLimit_isRefused() throws Exception {
        int id = toApproval(Map.of("recommendedAmount", 12000000));       // 1.2 crore recommended

        // nivara.approver can sanction up to 1 crore
        submit(id, "APPROVER", filled(approvalForm(id, "APPROVER"), Map.of()))
           .andExpect(status().isForbidden())
           .andExpect(jsonPath("$.detail", containsString("above your approval limit")));

        submit(id, "APPROVER", filled(approvalForm(id, "APPROVER"), Map.of("sanctionedAmount", 9000000)))
           .andExpect(status().isOk());
    }

    @Test
    void changesSinceTheCam_areShown_andMustBeReviewed() throws Exception {
        int id = toApproval(Map.of());

        // after the CAM, the valuation comes in lower than the declared value
        step(id, "NIVARA", "TECHNICAL", "trigger", "CREDIT", Map.of(), true).andExpect(status().isOk());
        step(id, "NIVARA", "TECHNICAL", "report", "OPS",
                Map.of("marketValue", 2500000, "distressValue", 2000000), true).andExpect(status().isOk());
        step(id, "NIVARA", "TECHNICAL", "approval", "CREDIT", Map.of("decision", "APPROVED"), true)
                .andExpect(status().isOk());

        Map<String, Object> form = approvalForm(id, "APPROVER");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> changes = (List<Map<String, Object>>) form.get("changes");
        Map<String, Object> pv = changes.stream().filter(c -> "propertyValue".equals(c.get("field")))
                .findFirst().orElseThrow(() -> new AssertionError("propertyValue change not shown: " + changes));
        assertEquals(3000000, ((Number) pv.get("atSubmission")).intValue());
        assertEquals(2500000, ((Number) pv.get("now")).intValue());

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) form.get("data");
        assertTrue(((Number) data.get("changesSinceCam")).intValue() > 0);

        // the approver has to confirm they reviewed the changes
        submit(id, "APPROVER", filled(form, Map.of("changesReviewed", false)))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.changesReviewed").value("Must be true"));
        submit(id, "APPROVER", filled(form, Map.of("changesReviewed", true)))
           .andExpect(status().isOk());
    }

    // ---------- helpers ----------

    /** A Nivara file with its CAM submitted by nivara.credit, now at Credit approval. */
    private int toApproval(Map<String, Object> camOverrides) throws Exception {
        int id = create("NIVARA", RAVI);
        toVerification(id, "NIVARA", 3);
        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);                                   // -> CAM
        completeOpenForm(id, "NIVARA", "CREDIT", camOverrides);
        move(id, "NIVARA", "CREDIT", 1);                                   // -> CREDIT_APPROVAL
        return id;
    }

    private Map<String, Object> approvalForm(int id, String who) throws Exception {
        String res = mvc.perform(get("/applications/{id}/forms", id).with(as("NIVARA", who)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(res, "$[?(@.key=='approval')]");
        return found.get(0);
    }

    private ResultActions submit(int id, String who, Map<String, Object> data) throws Exception {
        return mvc.perform(put("/applications/{id}/forms/approval", id).with(as("NIVARA", who))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("data", data, "submit", true))));
    }
}
