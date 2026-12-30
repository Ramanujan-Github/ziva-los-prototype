package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** A clean applicant with a co-applicant who has an NPA: the file must not slip through. */
class CoApplicantIntegrationTest extends ApiTestSupport {

    private static final String BAD = "COAPK1234D";

    private ResultActions view(int id, String path, String role) throws Exception {
        return mvc.perform(get("/applications/" + id + "/" + path).with(as("NIVARA", role)));
    }

    /** A file whose application form, with this co-applicant, is submitted. Nobody is checked yet. */
    private int withCoApplicant(String pan) throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", "COAPL1234E"));
        move(id, "NIVARA", "SALES", 2);                                            // -> APPLICATION
        completeOpenForm(id, "NIVARA", "SALES", Map.of("coApplicants", List.of(
                Map.of("name", "Meena Kumar", "relationship", "SPOUSE", "pan", pan, "mobile", "9876543211"))));
        return id;
    }

    @Test
    void theCheck_needsTheCoApplicantsOwnConsent_andTheRightRole() throws Exception {
        int id = withCoApplicant(BAD);
        view(id, "co-applicants", "SALES").andExpect(jsonPath("$[0].status").value("NOT_CHECKED"))
                .andExpect(jsonPath("$[0].askConsent").value(true));
        checkCoApplicant(id, "NIVARA", "SALES", BAD, false).andExpect(status().isBadRequest());
        checkCoApplicant(id, "NIVARA", "OPS", BAD, true).andExpect(status().isForbidden());
        checkCoApplicant(id, "VARTH", "SALES", BAD, true).andExpect(status().isNotFound());
        checkCoApplicant(id, "NIVARA", "SALES", "NOBDY1234F", true).andExpect(status().isNotFound());

        checkCoApplicant(id, "NIVARA", "SALES", BAD, true).andExpect(jsonPath("$[0].status").value("CHECKED"));
        view(id, "consents", "SALES").andExpect(jsonPath("$[*].person", hasItem("Meena Kumar")));
    }

    @Test
    void theirBadRecord_reachesCredit_butNotSales() throws Exception {
        int id = withCoApplicant(BAD);
        view(id, "customer-360", "CREDIT").andExpect(jsonPath("$.coApplicants[0].checked").value(false));
        checkCoApplicant(id, "NIVARA", "SALES", BAD, true)
                .andExpect(content().string(not(containsString("Bajaj"))));
        view(id, "history", "SALES").andExpect(content().string(not(containsString("Bajaj"))));

        view(id, "customer-360", "CREDIT").andExpect(jsonPath("$.coApplicants[0].risk.category").value("HIGH"))
                .andExpect(jsonPath("$.toRefer", hasItem(containsString("Meena Kumar is high risk"))));
        view(id, "risk", "CREDIT").andExpect(jsonPath("$.category").value("HIGH"))
                .andExpect(jsonPath("$.coApplicant").value(true));
    }

    @Test
    void theCam_waitsForTheCheck_andAPanInAnotherNameDoesNotPass() throws Exception {
        String wrongName = "COAPM1234Z";
        int id = withCoApplicant(wrongName);
        runIntegration(id, "NIVARA", "SALES", "BUREAU_PULL").andExpect(status().isOk());
        checkCoApplicant(id, "NIVARA", "SALES", wrongName, true).andExpect(jsonPath("$[0].status").value("FAILED"));

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES"))).andExpect(status().isOk());
        uploadAll(id, "NIVARA");
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES"))).andExpect(status().isOk());
        verifyAll(id, "NIVARA");
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "CREDIT"))).andExpect(status().isOk());

        view(id, "next", "CREDIT").andExpect(jsonPath("$.currentStage").doesNotExist())
                .andExpect(jsonPath("$.blockers", hasItem(containsString("Check the co-applicant first: Meena Kumar"))));
    }
}
