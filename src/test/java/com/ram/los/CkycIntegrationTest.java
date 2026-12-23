package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

/** Lead entry: fetch the customer's details from CKYC, or enter them manually. */
class CkycIntegrationTest extends ApiTestSupport {

    private static final String MOBILE = "9876543210";

    private ResultActions send(String who, String path, Map<String, Object> body) throws Exception {
        return mvc.perform(post(path).with(as("NIVARA", who))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions search(String pan, String mobile) throws Exception {
        return send("SALES", "/ckyc/search", Map.of("idType", "PAN", "idNumber", pan, "mobile", mobile));
    }

    private int idOf(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions otp(int id) throws Exception {
        return send("SALES", "/ckyc/" + id + "/otp", Map.of("consent", true));
    }

    private ResultActions download(int id, String otp) throws Exception {
        return send("SALES", "/ckyc/" + id + "/download", Map.of("otp", otp));
    }

    private int fetch(String pan) throws Exception {
        int id = idOf(search(pan, MOBILE));
        otp(id).andExpect(jsonPath("$.status").value("OTP_SENT"));
        download(id, "123456").andExpect(jsonPath("$.status").value("FETCHED"));
        return id;
    }

    /** RAVI's figures, from a CKYC fetch. */
    private ResultActions createFrom(int ckycId, String typedName) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("applicantName", typedName, "employmentType", "SALARIED",
                "income", 50000, "existingEmi", 5000, "propertyValue", 3000000, "loanAmount", 2000000,
                "tenureMonths", 240, "cibilScore", 720));
        body.put("ckycId", ckycId);
        return send("SALES", "/applications", body);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> form(int appId, String key) throws Exception {
        String res = mvc.perform(get("/applications/{id}/forms", appId).with(as("NIVARA", "SALES")))
                .andReturn().getResponse().getContentAsString();
        return ((List<Map<String, Object>>) JsonPath.read(res, "$[?(@.key=='" + key + "')].data")).get(0);
    }

    @Test
    void fetchedDetails_fillTheForms_andVerifiedOnesCannotBeChanged() throws Exception {
        int ckyc = fetch("CKYPA1234F");
        int app = idOf(createFrom(ckyc, "Somebody Else").andExpect(status().isCreated()));

        Map<String, Object> lead = form(app, "lead");
        assertNotEquals("Somebody Else", lead.get("applicantName"));               // the name comes from the record
        assertEquals("CKYPA1234F", lead.get("pan"));
        assertEquals(MOBILE, lead.get("mobile"));
        assertEquals("CKYC", lead.get("entryMode"));

        // a changed PAN or name in the request is ignored; the mobile can be changed
        completeOpenForm(app, "NIVARA", "SALES",
                Map.of("pan", "OTHER1234F", "applicantName", "Changed Name", "mobile", "9123456780"));
        Map<String, Object> saved = form(app, "lead");
        assertEquals("CKYPA1234F", saved.get("pan"));
        assertEquals(lead.get("applicantName"), saved.get("applicantName"));
        assertEquals("9123456780", saved.get("mobile"));

        move(app, "NIVARA", "SALES", 2);                                           // -> APPLICATION
        Map<String, Object> application = form(app, "application");
        for (String f : List.of("dateOfBirth", "gender", "fatherName", "currentAddress"))
            assertNotEquals(null, application.get(f), f);

        mvc.perform(get("/applications/{id}/history", app).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[*].reason", hasItem(containsString("Details fetched from CKYC"))));
    }

    @Test
    void nothingPersonalIsReturned_beforeConsentAndOtp() throws Exception {
        ResultActions found = search("CKYPB1234F", MOBILE)
                .andExpect(jsonPath("$.status").value("FOUND"))
                .andExpect(jsonPath("$.record").isEmpty())
                .andExpect(jsonPath("$.maskedName", containsString("*")));
        int id = idOf(found);

        send("SALES", "/ckyc/" + id + "/otp", Map.of("consent", false)).andExpect(status().isBadRequest());
        download(id, "123456").andExpect(status().isConflict());                   // no OTP sent yet
    }

    @Test
    void threeWrongOtps_endTheFetch_andTheLeadIsEnteredManually() throws Exception {
        int id = idOf(search("CKYPC1234F", MOBILE));
        otp(id);
        download(id, "000000").andExpect(jsonPath("$.status").value("OTP_SENT"))
                .andExpect(jsonPath("$.attemptsLeft").value(2));
        download(id, "000000");
        download(id, "000000").andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.record").isEmpty());
        download(id, "123456").andExpect(status().isConflict());

        int app = idOf(createFrom(id, "Ravi Kumar").andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicantName").value("Ravi Kumar")));
        Map<String, Object> lead = form(app, "lead");
        assertEquals("MANUAL", lead.get("entryMode"));
        assertEquals("CKYPC1234F", lead.get("pan"));                               // typed once, carried over
        assertNull(lead.get("ckycNumber"));
        mvc.perform(get("/applications/{id}/history", app).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[*].reason", hasItem(containsString("too many wrong OTPs"))));
    }

    @Test
    void notFound_serviceDown_andUnregisteredMobile_areNormalAnswers() throws Exception {
        search("CKYPD1234N", MOBILE).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NOT_FOUND"));
        search("CKYPD1234X", MOBILE).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNAVAILABLE"));
        int id = idOf(search("CKYPD1234F", "9876540000"));
        otp(id).andExpect(jsonPath("$.status").value("FOUND"))
               .andExpect(jsonPath("$.message", containsString("not the one registered")));
        search("BAD", MOBILE).andExpect(status().isBadRequest())
               .andExpect(jsonPath("$.errors.idNumber").exists());
    }

    @Test
    void aFetch_isUsedOnce_andOnlyByWhoStartedIt() throws Exception {
        int id = fetch("CKYPE1234F");
        send("CREDIT", "/ckyc/" + id + "/otp", Map.of("consent", true)).andExpect(status().isNotFound());
        mvc.perform(post("/ckyc/{id}/download", id).with(as("VARTH", "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"otp\":\"123456\"}"))
           .andExpect(status().isNotFound());

        int app = idOf(createFrom(id, "x").andExpect(status().isCreated()));
        createFrom(id, "x").andExpect(status().isConflict());

        // once the lead form is saved, a second fetch of the same PAN warns about the first file
        completeOpenForm(app, "NIVARA", "SALES", Map.of());
        int again = idOf(search("CKYPE1234F", MOBILE));
        otp(again);
        download(again, "123456").andExpect(jsonPath("$.existingApplications", hasItem(app)));
    }

    @Test
    void aClientWithoutCkyc_entersLeadsManuallyOnly() throws Exception {
        mvc.perform(post("/ckyc/search").with(as("VARTH", "SALES")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idType\":\"PAN\",\"idNumber\":\"CKYPF1234F\",\"mobile\":\"9876543210\"}"))
           .andExpect(status().isNotFound());
        create("VARTH", RAVI);
    }
}
