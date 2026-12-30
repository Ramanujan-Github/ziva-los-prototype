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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

/** Who may see what, on which consent, and that every look is logged. */
class PrivacyIntegrationTest extends ApiTestSupport {

    private ResultActions view(int id, String path, String role) throws Exception {
        return mvc.perform(get("/applications/" + id + "/" + path).with(as("NIVARA", role)));
    }

    /** A file at CAM for a customer with an NPA, every check run. */
    private int atCam(String pan) throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", pan));
        toVerification(id, "NIVARA", 3);
        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);
        runIntegration(id, "NIVARA", "CREDIT", "ACCOUNT_AGGREGATOR").andExpect(status().isOk());
        runIntegration(id, "NIVARA", "CREDIT", "LOAN_RECORDS").andExpect(status().isOk());
        return id;
    }

    @Test
    void salesNeverSeesTheCustomersLoansOrDefaults_onAnyEndpoint() throws Exception {
        int id = atCam("PRVPK1234D");
        view(id, "integrations", "CREDIT").andExpect(content().string(containsString("Bajaj Finance")));
        for (String path : List.of("integrations", "history", "forms", "tracks", "next"))
            view(id, path, "SALES").andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("Bajaj"))))
                    .andExpect(content().string(not(containsString("ICICI"))))
                    .andExpect(content().string(not(containsString("SUBSTANDARD"))));
        view(id, "integrations", "SALES")
                .andExpect(jsonPath("$[?(@.kind=='BUREAU_PULL')].lastResponse.score", hasItem(540)));   // the lead needs it
        view(id, "forms", "SALES").andExpect(jsonPath("$[*].key", not(hasItem("cam"))));
        view(id, "risk", "SALES").andExpect(status().isForbidden());
        view(id, "access-log", "SALES").andExpect(status().isForbidden());
    }

    @Test
    void aCreditReport_needsConsent_whichCanBeWithdrawn() throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", "PRVPL1234F"));
        move(id, "NIVARA", "SALES", 2);                                            // -> APPLICATION
        String run = "/applications/" + id + "/integrations/BUREAU_PULL";

        mvc.perform(post(run).with(as("NIVARA", "SALES"))).andExpect(status().isBadRequest());
        runIntegration(id, "NIVARA", "SALES", "BUREAU_PULL").andExpect(status().isOk());
        mvc.perform(post(run).with(as("NIVARA", "SALES"))).andExpect(status().isOk());   // the consent is still valid

        String res = view(id, "consents", "SALES").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("VALID")).andReturn().getResponse().getContentAsString();
        int consent = JsonPath.read(res, "$[0].id");
        mvc.perform(post("/applications/{id}/consents/{c}/withdraw", id, consent).with(as("VARTH", "SALES")))
           .andExpect(status().isNotFound());
        mvc.perform(post("/applications/{id}/consents/{c}/withdraw", id, consent).with(as("NIVARA", "SALES"))
                .contentType(MediaType.APPLICATION_JSON))
           .andExpect(jsonPath("$[0].status").value("WITHDRAWN"));
        mvc.perform(post(run).with(as("NIVARA", "SALES"))).andExpect(status().isBadRequest());
    }

    @Test
    void everyView_isLoggedOnce_andRefusedOnesAreNot() throws Exception {
        int id = create("NIVARA", RAVI);
        view(id, "forms", "OPS").andExpect(status().isOk());
        view(id, "history", "OPS").andExpect(status().isOk());                     // the same visit
        view(id, "customer-360", "OPS").andExpect(status().isOk());
        view(id, "customer-360", "SALES").andExpect(status().isForbidden());

        view(id, "access-log", "CREDIT")
                .andExpect(jsonPath("$[?(@.item=='CUSTOMER_360')].viewedBy", hasItem("nivara.ops [OPS]")))
                .andExpect(jsonPath("$[?(@.viewedBy=='nivara.ops [OPS]')].item", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$[?(@.item=='CUSTOMER_360')].viewedBy", not(hasItem("nivara.sales [SALES]"))));
    }
}
