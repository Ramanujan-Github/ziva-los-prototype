package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

/** A customer hides a loan: the bank statements show it, and the file waits for an explanation. */
class ObligationsIntegrationTest extends ApiTestSupport {

    /** Demo PAN: pays an unreported lender and a person every month. */
    private static final String HIDING_PAN = "OBLPK1234H";

    private ResultActions view(int id, String path, String role) throws Exception {
        return mvc.perform(get("/applications/" + id + "/" + path).with(as("NIVARA", role)));
    }

    private ResultActions decide(int id, String payee, boolean counted, String why) throws Exception {
        String res = view(id, "obligations", "CREDIT").andReturn().getResponse().getContentAsString();
        List<String> keys = JsonPath.read(res, "$.items[?(@.name=='" + payee + "')].key");
        return mvc.perform(post("/applications/{id}/obligations/decisions", id).with(as("NIVARA", "CREDIT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("key", keys.get(0), "counted", counted, "explanation", why))));
    }

    /** A file at CAM with the credit report and bank statements fetched. Declared EMIs: 5000. */
    private int atCam(String pan) throws Exception {
        int id = create("NIVARA", RAVI);
        completeOpenForm(id, "NIVARA", "SALES", Map.of("pan", pan));
        toVerification(id, "NIVARA", 3);
        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);
        runIntegration(id, "NIVARA", "CREDIT", "ACCOUNT_AGGREGATOR").andExpect(status().isOk());
        return id;
    }

    @Test
    void aHiddenLoan_blocksTheCam_untilExplained_andThenCountsTowardsFoir() throws Exception {
        int id = atCam(HIDING_PAN);
        view(id, "obligations", "CREDIT").andExpect(jsonPath("$.declared").value(5000.0))
                .andExpect(jsonPath("$.openQuestions").value(2));
        view(id, "customer-360", "CREDIT").andExpect(jsonPath("$.suggestion").value("ASK_CUSTOMER"));
        view(id, "next", "CREDIT").andExpect(jsonPath("$.blockers", hasItem(containsString("QUICKRUPEE"))));
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "CREDIT"))).andExpect(status().isConflict());

        double before = emi(id);
        decide(id, "K RAMESH", false, "House rent").andExpect(jsonPath("$.openQuestions").value(1));
        assertEquals(before, emi(id));                                              // rent is not an EMI
        decide(id, "QUICKRUPEE FINANCE", true, "App loan").andExpect(jsonPath("$.openQuestions").value(0));
        assertEquals(before + 6200, emi(id));

        // the advice uses the figure that now includes the hidden loan
        view(id, "customer-360", "CREDIT").andExpect(jsonPath("$.outsideLimits").value(true))
                .andExpect(jsonPath("$.fixes[?(@.type=='REDUCE_LOAN')]").exists());

        completeOpenForm(id, "NIVARA", "CREDIT", Map.of());
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$.currentStage").value("CREDIT_APPROVAL"));
        decide(id, "K RAMESH", true, "Changed my mind").andExpect(status().isConflict());   // closed after the CAM
        view(id, "history", "CREDIT").andExpect(jsonPath("$[*].reason", hasItem(containsString("not counted: House rent"))));
    }

    private double emi(int id) throws Exception {
        Number n = JsonPath.read(mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "CREDIT")))
                .andReturn().getResponse().getContentAsString(), "$.existingEmi");
        return n.doubleValue();
    }

    @Test
    void theCheckAndThe360View_areForCreditVisibleRolesOnly() throws Exception {
        int id = create("NIVARA", RAVI);
        view(id, "obligations", "SALES").andExpect(status().isForbidden());
        view(id, "customer-360", "SALES").andExpect(status().isForbidden());
        view(id, "obligations", "OPS").andExpect(status().isOk()).andExpect(jsonPath("$.canDecide").value(false));
        view(id, "customer-360", "OPS").andExpect(jsonPath("$.suggestion").value("INCOMPLETE"));
        mvc.perform(get("/applications/{id}/customer-360", id).with(as("VARTH", "CREDIT"))).andExpect(status().isNotFound());
    }

    @Test
    void riskCategory_comesFromTheRepaymentRecord_withReasons() throws Exception {
        int bad = atCam("RSKPK1234D");
        runIntegration(bad, "NIVARA", "CREDIT", "LOAN_RECORDS").andExpect(status().isOk());
        view(bad, "customer-360", "CREDIT").andExpect(jsonPath("$.risk.category").value("HIGH"))
                .andExpect(jsonPath("$.risk.existingCustomer").value(false))
                .andExpect(jsonPath("$.risk.reasons[*].text", hasItem(containsString("NPA"))))
                .andExpect(jsonPath("$.toRefer", hasItem(containsString("High risk"))));

        int good = atCam("RSKPK1234E");
        view(good, "customer-360", "CREDIT").andExpect(jsonPath("$.risk.category").value("INCOMPLETE"));
        runIntegration(good, "NIVARA", "CREDIT", "LOAN_RECORDS").andExpect(status().isOk());
        view(good, "customer-360", "CREDIT").andExpect(jsonPath("$.risk.category").value("LOW"))
                .andExpect(jsonPath("$.risk.existingCustomer").value(true));
    }
}
