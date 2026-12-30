package com.ram.los;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
abstract class ApiTestSupport {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JsonMapper json;

    protected static final byte[] PDF = "%PDF-1.4\n% test document\n".getBytes(StandardCharsets.US_ASCII);

    protected static final String RAVI = """
            {"applicantName":"Ravi Kumar","employmentType":"SALARIED","income":50000,
             "existingEmi":5000,"propertyValue":3000000,"loanAmount":2000000,
             "tenureMonths":240,"cibilScore":720}""";

    protected static final String RISKY = """
            {"applicantName":"Suresh Babu","employmentType":"SELF_EMP","income":60000,
             "existingEmi":8000,"propertyValue":4000000,"loanAmount":2500000,
             "tenureMonths":240,"cibilScore":600}""";

    /** The mock bureau reads 0300-0900 in a PAN's digits as the score: this PAN scores 600. */
    protected static final String RISKY_PAN = "RISKY0600K";

    /** Sensible values for track steps, so a cleared valuation doesn't set the property value to 1. */
    protected static final Map<String, Object> REALISTIC = Map.of(
            "marketValue", 3000000, "distressValue", 2400000, "decision", "APPROVED");

    /**
     * A logged-in user, as if they presented a valid JWT. "APPROVER" is the second credit
     * user (e.g. nivara.approver): role CREDIT, but a different person from nivara.credit.
     */
    protected static RequestPostProcessor as(String client, String who) {
        String role = "APPROVER".equals(who) ? "CREDIT" : who;
        String username = client.toLowerCase() + "." + who.toLowerCase();
        return jwt().jwt(j -> j.subject(username).claim("role", role).claim("client", client))
                    .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    protected int create(String client, String body) throws Exception {
        String res = mvc.perform(post("/applications").with(as(client, "SALES"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.id");
    }

    /**
     * Moves the file on. First completes the open form, runs the integrations the stage
     * requires, then submits the form again so it picks up their results.
     */
    protected void move(int id, String client, String role, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            checkCoApplicants(id, client, role);
            completeOpenForm(id, client, role, Map.of());
            if (runRequiredIntegrations(id, client, role) > 0)
                completeOpenForm(id, client, role, Map.of());
            mvc.perform(post("/applications/{id}/move", id).with(as(client, role)))
               .andExpect(status().isOk());
        }
    }

    // ---------- integrations ----------

    protected ResultActions runIntegration(int id, String client, String role, String kind) throws Exception {
        return mvc.perform(post("/applications/{id}/integrations/{kind}", id, kind).with(as(client, role))
                .contentType(MediaType.APPLICATION_JSON).content("{\"consent\":true}"));
    }

    /** Runs every integration the current stage requires that hasn't passed yet. Returns how many ran. */
    protected int runRequiredIntegrations(int id, String client, String role) throws Exception {
        String res = mvc.perform(get("/applications/{id}/integrations", id).with(as(client, role)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> all = JsonPath.read(res, "$[*]");
        int ran = 0;
        for (Map<String, Object> i : all)
            if (Boolean.TRUE.equals(i.get("requiredNow")) && Boolean.TRUE.equals(i.get("canRun"))
                    && !"SUCCESS".equals(i.get("lastStatus"))) {
                runIntegration(id, client, role, (String) i.get("kind")).andExpect(status().isOk());
                ran++;
            }
        return ran;
    }

    /** Runs the checks on every co-applicant that wasn't checked yet, if this role may. */
    protected void checkCoApplicants(int id, String client, String role) throws Exception {
        String res = mvc.perform(get("/applications/{id}/co-applicants", id).with(as(client, role)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> people = JsonPath.read(res, "$[*]");
        for (Map<String, Object> p : people)
            if (Boolean.TRUE.equals(p.get("canRun")) && "NOT_CHECKED".equals(p.get("status")))
                checkCoApplicant(id, client, role, (String) p.get("pan"), true).andExpect(status().isOk());
    }

    protected ResultActions checkCoApplicant(int id, String client, String role, String pan, boolean consent) throws Exception {
        return mvc.perform(post("/applications/{id}/co-applicants/check", id).with(as(client, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("pan", pan, "consent", consent))));
    }

    // ---------- forms ----------

    /** Fills every empty field of the open form with a valid sample value, applies overrides, and submits. */
    protected void completeOpenForm(int id, String client, String role, Map<String, Object> overrides) throws Exception {
        String res = mvc.perform(get("/applications/{id}/forms", id).with(as(client, role)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> open = JsonPath.read(res, "$[?(@.editable == true)]");

        for (Map<String, Object> form : open) {
            String body = json.writeValueAsString(Map.of("data", filled(form, overrides), "submit", true));
            mvc.perform(put("/applications/{id}/forms/{key}", id, form.get("key"))
                            .with(as(client, role))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
               .andExpect(status().isOk());
        }
    }

    /** A form's current values, with every empty field given a valid sample value, then the overrides. */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> filled(Map<String, Object> form, Map<String, Object> overrides) {
        Map<String, Object> data = new LinkedHashMap<>((Map<String, Object>) form.get("data"));
        Map<String, Object> def = (Map<String, Object>) form.get("definition");

        for (Map<String, Object> s : (List<Map<String, Object>>) def.get("sections")) {
            List<Map<String, Object>> fields = (List<Map<String, Object>>) s.get("fields");
            if (Boolean.TRUE.equals(s.get("repeat"))) {
                int n = s.get("minItems") == null ? 1 : ((Number) s.get("minItems")).intValue();
                List<Map<String, Object>> items = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    for (Map<String, Object> f : fields) item.put((String) f.get("key"), sample(f));
                    items.add(item);
                }
                data.put((String) s.get("key"), items);
            } else {
                for (Map<String, Object> f : fields) {
                    String k = (String) f.get("key");
                    if (data.get(k) == null) data.put(k, sample(f));
                }
            }
        }
        data.putAll(overrides);
        return data;
    }

    /** A valid value for a field definition. */
    @SuppressWarnings("unchecked")
    protected Object sample(Map<String, Object> f) {
        String type = (String) f.get("type");
        if (f.get("example") != null && !"NUMBER".equals(type) && !"MONEY".equals(type)) return f.get("example");
        if (f.get("requiredValue") != null) {
            String rv = f.get("requiredValue").toString();
            return "BOOLEAN".equals(type) ? Boolean.valueOf(rv) : rv;
        }
        return switch (type) {
            case "NUMBER", "MONEY" -> f.get("min") != null ? f.get("min") : 1;
            case "DATE" -> LocalDate.now().plusDays(30).toString();
            case "SELECT" -> ((List<Object>) f.get("options")).get(0);
            case "BOOLEAN" -> true;
            case "EMAIL" -> "test@example.com";
            case "PHONE" -> "9876543210";
            default -> "Test value";
        };
    }

    // ---------- documents ----------

    protected String checklist(int id, String client) throws Exception {
        return mvc.perform(get("/applications/{id}/documents", id).with(as(client, "CREDIT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    protected void upload(int id, String client, String type) throws Exception {
        mvc.perform(multipart("/applications/{id}/documents/{type}", id, type)
                        .file(new MockMultipartFile("file", type.toLowerCase() + ".pdf", "application/pdf", PDF))
                        .with(as(client, "SALES")))
           .andExpect(status().isOk());
    }

    protected void uploadAll(int id, String client) throws Exception {
        List<String> types = JsonPath.read(checklist(id, client), "$.items[*].type");
        for (String t : types) upload(id, client, t);
    }

    protected void verifyAll(int id, String client) throws Exception {
        List<Integer> ids = JsonPath.read(checklist(id, client), "$.items[?(@.status=='UPLOADED')].documentId");
        for (int docId : ids)
            mvc.perform(post("/documents/{d}/verify", docId).with(as(client, "CREDIT")))
               .andExpect(status().isOk());
    }

    /** Sales moves to the upload stage, uploads everything, then moves into verification. */
    protected void toVerification(int id, String client, int movesToUploadStage) throws Exception {
        move(id, client, "SALES", movesToUploadStage);
        uploadAll(id, client);
        move(id, client, "SALES", 1);
    }

    // ---------- tracks ----------

    protected String tracks(int id, String client) throws Exception {
        return mvc.perform(get("/applications/{id}/tracks", id).with(as(client, "CREDIT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> track(int id, String client, String type) throws Exception {
        List<Map<String, Object>> found = JsonPath.read(tracks(id, client), "$[?(@.trackType=='" + type + "')]");
        if (found.isEmpty()) throw new AssertionError("No " + type + " track on application " + id);
        return found.get(0);
    }

    protected List<Integer> trackIds(int id, String client) throws Exception {
        return JsonPath.read(tracks(id, client), "$[*].id");
    }

    /** Saves or submits a step of a track with sample values plus the overrides. */
    @SuppressWarnings("unchecked")
    protected ResultActions step(int id, String client, String type, String stepKey, String role,
                                 Map<String, Object> overrides, boolean submit) throws Exception {
        Map<String, Object> t = track(id, client, type);
        Map<String, Object> step = ((List<Map<String, Object>>) t.get("steps")).stream()
                .filter(st -> stepKey.equals(st.get("key"))).findFirst()
                .orElseThrow(() -> new AssertionError(type + " has no step " + stepKey));
        Map<String, Object> data = submit ? filled(step, overrides) : new LinkedHashMap<>(overrides);
        return mvc.perform(put("/tracks/{t}/steps/{s}", t.get("id"), stepKey).with(as(client, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("data", data, "submit", submit))));
    }

    /** Works every pending track to CLEARED: flow tracks step by step (approving), others by hand. */
    @SuppressWarnings("unchecked")
    protected void clearAllTracks(int id, String client) throws Exception {
        for (int guard = 0; guard < 50; guard++) {
            List<Map<String, Object>> pending = JsonPath.read(tracks(id, client), "$[?(@.status=='PENDING')]");
            if (pending.isEmpty()) return;
            Map<String, Object> t = pending.get(0);
            if (!Boolean.TRUE.equals(t.get("hasFlow"))) {
                mvc.perform(patch("/tracks/{t}", t.get("id")).param("status", "CLEARED").with(as(client, "CREDIT")))
                   .andExpect(status().isOk());
                continue;
            }
            String key = (String) t.get("currentStep");
            Map<String, Object> st = ((List<Map<String, Object>>) t.get("steps")).stream()
                    .filter(x -> key.equals(x.get("key"))).findFirst().orElseThrow();
            step(id, client, (String) t.get("trackType"), key, (String) st.get("owner"), REALISTIC, true)
                    .andExpect(status().isOk());
        }
        throw new AssertionError("Tracks did not clear");
    }
}