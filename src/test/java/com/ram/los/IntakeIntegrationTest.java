package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

/** Quick start: PAN, mobile and loan amount, with everything else fetched or falling back. */
class IntakeIntegrationTest extends ApiTestSupport {

    private static final Map<String, Object> OTP = Map.of("otp", "123456");
    private static final Map<String, Object> YES = Map.of("consent", true);

    private ResultActions send(String client, String path, Map<String, Object> body) throws Exception {
        return mvc.perform(post(path).with(as(client, "SALES"))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions start(String pan, String mobile) throws Exception {
        return send("NIVARA", "/intake", Map.of("pan", pan, "mobile", mobile, "loanAmount", 2000000, "consent", true));
    }

    private int startId(String pan, String mobile) throws Exception {
        return idOf(start(pan, mobile).andExpect(status().isCreated()));
    }

    private ResultActions step(int id, String path, Map<String, Object> body) throws Exception {
        return send("NIVARA", "/intake/" + id + "/" + path, body);
    }

    private ResultActions skip(int id, String source) throws Exception {
        return step(id, "skip", Map.of("source", source));
    }

    private ResultActions create(int id, Map<String, Object> overrides) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("employmentType", "SALARIED", "income", 50000,
                "existingEmi", 20000, "propertyValue", 3000000, "loanAmount", 2000000, "tenureMonths", 240,
                "addressIsCurrent", true));
        body.putAll(overrides);
        return step(id, "application", body);
    }

    private int idOf(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private Map<String, Object> lead(int app) throws Exception {
        String res = mvc.perform(get("/applications/{id}/forms", app).with(as("NIVARA", "SALES")))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(res, "$[?(@.key=='lead')].data");
        return found.get(0);
    }

    @Test
    void ckycRoute_fetchesEverything_andTheChecksCountTowardsLaterStages() throws Exception {
        int id = startId("QSTPA1234F", "9876543210");
        step(id, "ckyc/otp", YES).andExpect(jsonPath("$.ckyc.status").value("OTP_SENT"));
        step(id, "ckyc/fetch", OTP).andExpect(jsonPath("$.identitySource").value("CKYC"))
                .andExpect(jsonPath("$.panCheck.passed").value(true));
        step(id, "credit-report", YES).andExpect(jsonPath("$.creditReport.response.score").exists());
        step(id, "bank-statements", YES).andExpect(jsonPath("$.bankStatements.response.avgMonthlyCredit").exists());

        int app = idOf(create(id, Map.of()).andExpect(status().isCreated()));
        assertEquals("CKYC", lead(app).get("entryMode"));
        assertEquals("QSTPA1234F", lead(app).get("pan"));

        // PAN verification and the bureau pull are already done, so the forms alone move the file on
        completeOpenForm(app, "NIVARA", "SALES", Map.of());
        for (String stage : List.of("LOGIN_FEE", "APPLICATION", "DOC_COLLECTION")) {
            mvc.perform(post("/applications/{id}/move", app).with(as("NIVARA", "SALES")))
               .andExpect(jsonPath("$.currentStage").value(stage));
            if (!stage.equals("DOC_COLLECTION")) completeOpenForm(app, "NIVARA", "SALES", Map.of());
        }
        create(id, Map.of()).andExpect(status().isConflict());                     // used once
    }

    @Test
    void eachSourceFallsBackToTheNext_andTheAuditTrailSaysWhy() throws Exception {
        int id = idOf(start("QSTPB1234N", "9876541111").andExpect(jsonPath("$.currentStep").value("DIGILOCKER")));
        step(id, "digilocker/otp", YES).andExpect(jsonPath("$.currentStep").value("AADHAAR_QR"));
        step(id, "aadhaar-qr", Map.of("qrText", "DEMO-AADHAAR-QR-DAMAGED", "faceMatched", true))
                .andExpect(jsonPath("$.currentStep").value("AADHAAR_QR"));         // can try again
        step(id, "aadhaar-qr", Map.of("qrText", "DEMO-AADHAAR-QR-ALTERED", "faceMatched", true))
                .andExpect(jsonPath("$.currentStep").value("MANUAL"));
        step(id, "manual", Map.of("fullName", "Kavitha Selvam", "dateOfBirth", "1990-05-01", "gender", "FEMALE",
                "currentAddress", "1, Main Road, Salem", "originalsSeen", true))
                .andExpect(jsonPath("$.identitySource").value("MANUAL"));

        create(id, Map.of()).andExpect(status().isBadRequest())                    // no credit report: score needed
                .andExpect(jsonPath("$.errors.cibilScore").exists());
        int app = idOf(create(id, Map.of("cibilScore", 710)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicantName").value("Kavitha Selvam")));
        assertEquals("MANUAL", lead(app).get("entryMode"));
        mvc.perform(get("/applications/{id}/history", app).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[*].reason", hasItem(containsString("CKYC: No record found"))))
           .andExpect(jsonPath("$[*].reason", hasItem(containsString("signature is not valid"))));
    }

    @Test
    void digilockerAndQr_giveTheIdentity_withOnlyTheLastFourAadhaarDigits() throws Exception {
        int dl = startId("QSTPC1234N", "9876543210");
        step(dl, "digilocker/otp", YES).andExpect(jsonPath("$.digilockerOtpSent").value(true));
        step(dl, "digilocker/fetch", OTP).andExpect(jsonPath("$.identitySource").value("DIGILOCKER"))
                .andExpect(jsonPath("$.identity.aadhaarLast4", org.hamcrest.Matchers.matchesPattern("[0-9]{4}")));

        int qr = startId("QSTPC1234X", "9876543210");                              // CKYC down
        skip(qr, "DIGILOCKER");
        Map<String, Object> card = Map.of("qrText", "DEMO-AADHAAR-QR", "faceMatched", false);
        step(qr, "aadhaar-qr", card).andExpect(status().isBadRequest());
        step(qr, "aadhaar-qr", Map.of("qrText", "DEMO-AADHAAR-QR", "faceMatched", true))
                .andExpect(jsonPath("$.identitySource").value("AADHAAR_QR"));
        create(qr, Map.of("cibilScore", 700, "addressIsCurrent", false)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newAddress").exists());
        create(qr, Map.of("cibilScore", 700, "addressIsCurrent", false, "newAddress", "New Street, Chennai"))
                .andExpect(status().isCreated());
    }

    @Test
    void stepsCannotBeJumped_andBadPansAreRefused() throws Exception {
        int id = startId("QSTPD1234F", "9876543210");                              // CKYC found
        step(id, "manual", Map.of("fullName", "X", "dateOfBirth", "1990-05-01", "gender", "MALE",
                "currentAddress", "Y", "originalsSeen", true)).andExpect(status().isConflict());
        step(id, "credit-report", YES).andExpect(status().isConflict());
        create(id, Map.of()).andExpect(status().isConflict());

        start("INVLD1234K", "9876543210").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.pan").exists());
        send("NIVARA", "/intake", Map.of("pan", "QSTPD1234F", "mobile", "9876543210", "loanAmount", 1, "consent", false))
                .andExpect(status().isBadRequest());
        send("VARTH", "/intake", Map.of("pan", "QSTPD1234F", "mobile", "9876543210", "loanAmount", 1, "consent", true))
                .andExpect(status().isNotFound());
    }

    @Test
    void aPanInAnotherName_isFlagged_andStaysCorrectable() throws Exception {
        int id = startId("QSTPE1234Z", "9876543210");
        step(id, "ckyc/otp", YES);
        step(id, "ckyc/fetch", OTP).andExpect(jsonPath("$.panCheck.passed").value(false));
        int app = idOf(create(id, Map.of("cibilScore", 700)).andExpect(status().isCreated()));

        completeOpenForm(app, "NIVARA", "SALES", Map.of());
        mvc.perform(post("/applications/{id}/move", app).with(as("NIVARA", "SALES"))).andExpect(status().isConflict());
        completeOpenForm(app, "NIVARA", "SALES", Map.of("pan", "QSTPE1234F"));
        assertEquals("QSTPE1234F", lead(app).get("pan"));
    }

    @Test
    void earlyEligibility_usesTheClientsRules_andShowsNoCreditFigures() throws Exception {
        int id = startId("QSTPG1234F", "9876543210");
        step(id, "ckyc/otp", YES);
        step(id, "ckyc/fetch", OTP);
        Map<String, Object> good = Map.of("employmentType", "SALARIED", "income", 100000, "existingEmi", 0,
                "propertyValue", 3000000, "loanAmount", 2000000, "tenureMonths", 240, "cibilScore", 750);
        step(id, "eligibility", good).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("LIKELY")).andExpect(jsonPath("$.foir").doesNotExist());

        Map<String, Object> weak = new HashMap<>(good);
        weak.put("cibilScore", 600);
        weak.put("loanAmount", 2900000);
        step(id, "eligibility", weak).andExpect(jsonPath("$.result").value("NEEDS_REVIEW"))
                .andExpect(jsonPath("$.reasons", hasItem(containsString("below 650"))))
                .andExpect(jsonPath("$.reasons", hasItem(containsString("property's value"))));

        Map<String, Object> no = new HashMap<>(good);
        no.put("existingEmi", 60000);
        step(id, "eligibility", no).andExpect(jsonPath("$.result").value("NOT_ELIGIBLE"));
    }
}
