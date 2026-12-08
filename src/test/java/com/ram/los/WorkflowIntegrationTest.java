package com.ram.los;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkflowIntegrationTest extends ApiTestSupport {

    // ---------- security ----------

    @Test
    void noToken_isRejected() throws Exception {
        mvc.perform(get("/applications")).andExpect(status().isUnauthorized());
    }

    @Test
    void login_withWrongPassword_isRejected() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody\",\"password\":\"wrong\"}"))
           .andExpect(status().isUnauthorized())
           .andExpect(jsonPath("$.detail").value("Invalid username or password"));
    }

    @Test
    void otherClientsApplications_areInvisible() throws Exception {
        int varthApp = create("VARTH", RAVI);

        mvc.perform(get("/applications/{id}", varthApp).with(as("NIVARA", "CREDIT")))
           .andExpect(status().isNotFound());
        mvc.perform(get("/applications").with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[*].id", not(hasItem(varthApp))));
        mvc.perform(post("/applications/{id}/move", varthApp).with(as("NIVARA", "SALES")))
           .andExpect(status().isNotFound());
        mvc.perform(get("/applications/{id}/documents", varthApp).with(as("NIVARA", "SALES")))
           .andExpect(status().isNotFound());
    }

    @Test
    void onlySales_canCreate() throws Exception {
        mvc.perform(post("/applications").with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content(RAVI))
           .andExpect(status().isForbidden());
    }

    @Test
    void creditAssessment_hiddenFromSales() throws Exception {
        int id = create("NIVARA", RAVI);

        mvc.perform(get("/applications/{id}/credit", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isForbidden());
        mvc.perform(get("/applications/{id}/credit", id).with(as("NIVARA", "CREDIT")))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.emi").exists());
    }

    // ---------- workflow ----------

    @Test
    void fullNivaraFlow_withDocuments_sendBack_gate_andDisbursal() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 3);                                   // -> DOC_COLLECTION

        // can't leave collection without documents
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("Upload required documents")));

        uploadAll(id, "NIVARA");
        move(id, "NIVARA", "SALES", 1);                                   // -> DOC_VERIFICATION

        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[*].trackType", containsInAnyOrder( "TECHNICAL", "RCU", "LEGAL")));

        // wrong role is blocked
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isForbidden());

        // can't leave verification until documents are verified
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "CREDIT")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("must be verified")));

        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);                                  // -> CAM

        // send-back needs a reason
        mvc.perform(post("/applications/{id}/send-back", id).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStage\":\"DOC_VERIFICATION\",\"reason\":\"\"}"))
           .andExpect(status().isBadRequest());
        mvc.perform(post("/applications/{id}/send-back", id).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStage\":\"DOC_VERIFICATION\",\"reason\":\"Salary slip unclear\",\"category\":\"DOCUMENT_UNCLEAR\"}"))
           .andExpect(jsonPath("$.currentStage").value("DOC_VERIFICATION"));

        move(id, "NIVARA", "CREDIT", 2);                                  // -> CREDIT_APPROVAL (CAM submitted)
        move(id, "NIVARA", "APPROVER", 1);                                // approved by a second person -> SANCTION

        // disbursement blocked while tracks are pending
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "OPS")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("Pending tracks")));

         clearAllTracks(id, "NIVARA");

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "OPS")))
           .andExpect(jsonPath("$.currentStage").value("DISBURSED"))
           .andExpect(jsonPath("$.status").value("COMPLETED"));

        // audit trail names the people who acted, including document and form events
        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "OPS")))
           .andExpect(jsonPath("$[*].actedBy", hasItem("nivara.credit [CREDIT]")))
           .andExpect(jsonPath("$[*].action", hasItems("DOC_UPLOADED", "DOC_VERIFIED", "FORM_SUBMITTED",
                   "TRACK_STEP_SUBMITTED", "TRACK_CLEARED")))
           .andExpect(jsonPath("$[?(@.action=='SEND_BACK')].reason", hasItem("Salary slip unclear")));
    }

    @Test
    void riskyApplicant_getsRuleTriggeredCreditVerification() throws Exception {
        int id = create("NIVARA", RISKY);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", RISKY_PAN));   // bureau returns 600
        toVerification(id, "NIVARA", 3);

        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[*].trackType", hasItem("CREDIT_VERIF")))
           .andExpect(jsonPath("$[?(@.trackType=='CREDIT_VERIF')].triggeredBy",
                   hasItem(containsString("cibilScore LT 650"))));
    }

    @Test
    void varth_usesItsOwnFlow_fromConfig() throws Exception {
        int id = create("VARTH", RAVI);
        toVerification(id, "VARTH", 1);                                   // Varth uploads at APPLICATION

        mvc.perform(get("/applications/{id}", id).with(as("VARTH", "CREDIT")))
           .andExpect(jsonPath("$.currentStage").value("DOC_VERIFICATION"));
        mvc.perform(get("/applications/{id}/tracks", id).with(as("VARTH", "CREDIT")))
           .andExpect(jsonPath("$[*].trackType", not(hasItem("LEGAL"))));
    }

    @Test
    void rejectedApplication_cannotMove() throws Exception {
        int id = create("NIVARA", RAVI);
        mvc.perform(post("/applications/{id}/reject", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Duplicate lead\"}"))
           .andExpect(jsonPath("$.status").value("REJECTED"));

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict());
    }

    // ---------- validation ----------

    @Test
    void invalidInput_returnsFieldErrors() throws Exception {
        mvc.perform(post("/applications").with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RAVI.replace("720", "950").replace("Ravi Kumar", "")))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.cibilScore").exists())
           .andExpect(jsonPath("$.errors.applicantName").exists());
    }
}