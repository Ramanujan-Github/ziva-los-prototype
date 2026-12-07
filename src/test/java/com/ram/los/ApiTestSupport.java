package com.ram.los;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
abstract class ApiTestSupport {

    @Autowired
    protected MockMvc mvc;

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

    protected void move(int id, String client, String role, int times) throws Exception {
        for (int i = 0; i < times; i++)
            mvc.perform(post("/applications/{id}/move", id).with(as(client, role)))
               .andExpect(status().isOk());
    }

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