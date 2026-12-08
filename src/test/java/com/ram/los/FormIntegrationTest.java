package com.ram.los;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FormIntegrationTest extends ApiTestSupport {

    private String save(Map<String, Object> data, boolean submit) throws Exception {
        return json.writeValueAsString(Map.of("data", data, "submit", submit));
    }

    @Test
    void leadForm_isPrefilledFromTheApplication() throws Exception {
        int id = create("NIVARA", RAVI);

        mvc.perform(get("/applications/{id}/forms", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[0].key").value("lead"))
           .andExpect(jsonPath("$[0].status").value("NOT_STARTED"))
           .andExpect(jsonPath("$[0].editable").value(true))
           .andExpect(jsonPath("$[0].data.applicantName").value("Ravi Kumar"))
           .andExpect(jsonPath("$[0].data.employmentType").value("SALARIED"));
    }

    @Test
    void stageCannotBeLeft_untilFormIsSubmitted() throws Exception {
        int id = create("NIVARA", RAVI);

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("Lead details")));

        completeOpenForm(id, "NIVARA", "SALES", Map.of());
        runRequiredIntegrations(id, "NIVARA", "SALES");                   // PAN verification
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.currentStage").value("LOGIN_FEE"));
    }

    @Test
    void drafts_saveWithoutValidation_submitValidates() throws Exception {
        int id = create("NIVARA", RAVI);

        mvc.perform(put("/applications/{id}/forms/lead", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content(save(Map.of("pan", "bad"), false)))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("DRAFT"));

        mvc.perform(put("/applications/{id}/forms/lead", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content(save(Map.of("pan", "bad"), true)))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.pan").value("Invalid format"))
           .andExpect(jsonPath("$.errors.mobile").value("Required"));
    }

    @Test
    void loginFee_showsOnlyTheChosenMethodsFields_andMustBePaid() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 1);                                   // -> LOGIN_FEE

        mvc.perform(put("/applications/{id}/forms/loginFee", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(save(Map.of("feeAmount", 2500, "paymentMode", "CHEQUE",
                                "paymentDate", "2026-12-08", "feeStatus", "PENDING"), true)))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.feeStatus").value("Must be PAID"))
           .andExpect(jsonPath("$.errors.chequeNumber").value("Required"))
           .andExpect(jsonPath("$.errors.upiTransactionId").doesNotExist())
           .andExpect(jsonPath("$.errors.utrNumber").doesNotExist());
    }

    @Test
    void submittedValues_writeBackToTheApplication() throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("income", 80000, "loanAmount", 1500000));

        mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.income").value(80000.0))
           .andExpect(jsonPath("$.loanAmount").value(1500000.0));

        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[*].action", hasItem("FORM_SUBMITTED")));
    }

    @Test
    void applicationForm_needsACoApplicant_andTwoReferences() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 2);                                   // -> APPLICATION

        mvc.perform(put("/applications/{id}/forms/application", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(save(Map.of("coApplicants", List.of(), "references", List.of(Map.of("name", "A"))), true)))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.coApplicants").value("At least 1 required"))
           .andExpect(jsonPath("$.errors.references").value("At least 2 required"))
           .andExpect(jsonPath("$.errors['references[0].mobile']").value("Required"));
    }

    @Test
    void conditionalSections_dependOnEmploymentType() throws Exception {
        int id = create("NIVARA", RISKY);                                  // self-employed
        move(id, "NIVARA", "SALES", 2);                                   // -> APPLICATION

        // Business fields are required for self-employed; employer fields are not
        mvc.perform(put("/applications/{id}/forms/application", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content(save(Map.of(), true)))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.businessName").value("Required"))
           .andExpect(jsonPath("$.errors.employerName").doesNotExist());
    }

    @Test
    void onlyTheStageOwner_canEdit() throws Exception {
        int id = create("NIVARA", RAVI);

        mvc.perform(put("/applications/{id}/forms/lead", id).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content(save(Map.of(), false)))
           .andExpect(status().isForbidden());

        // and a later stage's form can't be filled early
        mvc.perform(put("/applications/{id}/forms/application", id).with(as("NIVARA", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content(save(Map.of(), false)))
           .andExpect(status().isConflict());
    }

    @Test
    void clientsWithoutForms_areUnaffected() throws Exception {
        int id = create("VARTH", RAVI);
        mvc.perform(get("/applications/{id}/forms", id).with(as("VARTH", "SALES")))
           .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(post("/applications/{id}/move", id).with(as("VARTH", "SALES")))
           .andExpect(status().isOk());
    }
}