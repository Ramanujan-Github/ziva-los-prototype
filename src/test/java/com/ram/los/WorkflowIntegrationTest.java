package com.ram.los;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class WorkflowIntegrationTest {

    @Autowired
    MockMvc mvc;

    private static final String RAVI = """
            {"applicantName":"Ravi Kumar","employmentType":"SALARIED","income":50000,
             "existingEmi":5000,"propertyValue":3000000,"loanAmount":2000000,
             "tenureMonths":240,"cibilScore":720}""";

    private static final String RISKY = """
            {"applicantName":"Suresh Babu","employmentType":"SELF_EMP","income":60000,
             "existingEmi":8000,"propertyValue":4000000,"loanAmount":2500000,
             "tenureMonths":240,"cibilScore":600}""";

    // ---------- helpers ----------

    /** A logged-in user, as if they presented a valid JWT. */
    private static RequestPostProcessor as(String client, String role) {
        String username = client.toLowerCase() + "." + role.toLowerCase();
        return jwt().jwt(j -> j.subject(username).claim("role", role).claim("client", client))
                    .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private int create(String client, String body) throws Exception {
        String res = mvc.perform(post("/applications").with(as(client, "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.id");
    }

    private void move(int id, String client, String role, int times) throws Exception {
        for (int i = 0; i < times; i++)
            mvc.perform(post("/applications/{id}/move", id).with(as(client, role)))
               .andExpect(status().isOk());
    }

    private List<Integer> trackIds(int id, String client) throws Exception {
        String res = mvc.perform(get("/applications/{id}/tracks", id).with(as(client, "CREDIT")))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$[*].id");
    }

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
    }

    @Test
    void onlySales_canCreate() throws Exception {
        mvc.perform(post("/applications").with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content(RAVI))
           .andExpect(status().isForbidden());
    }

    // ---------- workflow ----------

    @Test
    void fullNivaraFlow_withSendBack_gate_andDisbursal() throws Exception {
        int id = create("NIVARA", RAVI);

        move(id, "NIVARA", "SALES", 3);                                   // -> DOC_VERIFICATION
        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[*].trackType", containsInAnyOrder("CAM", "RCU", "LEGAL")));

        // wrong role is blocked
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isForbidden());

        move(id, "NIVARA", "CREDIT", 1);                                  // -> CAM

        // send-back needs a reason
        mvc.perform(post("/applications/{id}/send-back", id).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStage\":\"DOC_VERIFICATION\",\"reason\":\"\"}"))
           .andExpect(status().isBadRequest());
        mvc.perform(post("/applications/{id}/send-back", id).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStage\":\"DOC_VERIFICATION\",\"reason\":\"Salary slip unclear\"}"))
           .andExpect(jsonPath("$.currentStage").value("DOC_VERIFICATION"));

        move(id, "NIVARA", "CREDIT", 3);                                  // -> SANCTION

        // disbursement blocked while tracks are pending
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "OPS")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("Pending tracks")));

        for (int trackId : trackIds(id, "NIVARA"))
            mvc.perform(patch("/tracks/{t}", trackId).param("status", "CLEARED").with(as("NIVARA", "CREDIT")))
               .andExpect(status().isOk());

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "OPS")))
           .andExpect(jsonPath("$.currentStage").value("DISBURSED"))
           .andExpect(jsonPath("$.status").value("COMPLETED"));

        // audit trail names the people who acted
        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "OPS")))
           .andExpect(jsonPath("$[*].actedBy", hasItem("nivara.credit [CREDIT]")))
           .andExpect(jsonPath("$[?(@.action=='SEND_BACK')].reason", hasItem("Salary slip unclear")));
    }

    @Test
    void riskyApplicant_getsRuleTriggeredCreditVerification() throws Exception {
        int id = create("NIVARA", RISKY);
        move(id, "NIVARA", "SALES", 3);

        mvc.perform(get("/applications/{id}/tracks", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$[*].trackType", hasItem("CREDIT_VERIF")))
           .andExpect(jsonPath("$[?(@.trackType=='CREDIT_VERIF')].triggeredBy",
                   hasItem(containsString("cibilScore LT 650"))));
    }

    @Test
    void varth_usesItsOwnFlow_fromConfig() throws Exception {
        int id = create("VARTH", RAVI);
        move(id, "VARTH", "SALES", 2);                                    // no DOC_COLLECTION for Varth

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