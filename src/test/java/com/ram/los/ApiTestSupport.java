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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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

    /** A logged-in user, as if they presented a valid JWT. */
    protected static RequestPostProcessor as(String client, String role) {
        String username = client.toLowerCase() + "." + role.toLowerCase();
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

    /** Moves the file on, completing any form that is open at the current stage first. */
    protected void move(int id, String client, String role, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            completeOpenForm(id, client, role, Map.of());
            mvc.perform(post("/applications/{id}/move", id).with(as(client, role)))
               .andExpect(status().isOk());
        }
    }

    // ---------- forms ----------

    /** Fills every empty field of the open form with a valid sample value, applies overrides, and submits. */
    @SuppressWarnings("unchecked")
    protected void completeOpenForm(int id, String client, String role, Map<String, Object> overrides) throws Exception {
        String res = mvc.perform(get("/applications/{id}/forms", id).with(as(client, role)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> open = JsonPath.read(res, "$[?(@.editable == true)]");

        for (Map<String, Object> form : open) {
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

            String body = json.writeValueAsString(Map.of("data", data, "submit", true));
            mvc.perform(put("/applications/{id}/forms/{key}", id, form.get("key"))
                            .with(as(client, role))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
               .andExpect(status().isOk());
        }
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

    protected List<Integer> trackIds(int id, String client) throws Exception {
        String res = mvc.perform(get("/applications/{id}/tracks", id).with(as(client, "CREDIT")))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$[*].id");
    }
}