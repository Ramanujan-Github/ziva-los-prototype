package com.ram.los;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

class DocumentIntegrationTest extends ApiTestSupport {

    @Test
    void checklist_dependsOnApplicantProfile() throws Exception {
        int salaried = create("NIVARA", RAVI);
        int selfEmployed = create("NIVARA", RISKY);

        mvc.perform(get("/applications/{id}/documents", salaried).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.items[*].type", hasItem("SALARY_SLIPS")))
           .andExpect(jsonPath("$.items[*].type", not(hasItem("ITR"))))
           .andExpect(jsonPath("$.items[*].status", everyItem(is("MISSING"))));

        mvc.perform(get("/applications/{id}/documents", selfEmployed).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.items[*].type", hasItems("ITR", "BUSINESS_PROOF")))
           .andExpect(jsonPath("$.items[*].type", not(hasItem("SALARY_SLIPS"))));
    }

    @Test
    void uploads_areOpenFromApplication_andDueByDocCollection() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 2);                                    // -> APPLICATION
        upload(id, "NIVARA", "PAN");                                       // allowed already

        move(id, "NIVARA", "SALES", 1);                                    // -> DOC_COLLECTION
        mvc.perform(get("/applications/{id}/documents", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$.items[?(@.type=='PAN')].status", hasItem("UPLOADED")));

        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("Upload required documents")));
    }

    @Test
    void uploads_notOpenBeforeApplication_andOnlyForSales() throws Exception {
        int id = create("NIVARA", RAVI);                                  // at LEAD

        mvc.perform(multipart("/applications/{id}/documents/PAN", id)
                        .file(new MockMultipartFile("file", "pan.pdf", "application/pdf", PDF))
                        .with(as("NIVARA", "SALES")))
           .andExpect(status().isConflict());                              // too early

        move(id, "NIVARA", "SALES", 3);                                    // -> DOC_COLLECTION

        mvc.perform(multipart("/applications/{id}/documents/PAN", id)
                        .file(new MockMultipartFile("file", "pan.pdf", "application/pdf", PDF))
                        .with(as("NIVARA", "CREDIT")))
           .andExpect(status().isForbidden());                             // wrong role
    }

    @Test
    void fakeFiles_andUnknownTypes_areRejected() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 3);

        // a text file renamed to .pdf
        mvc.perform(multipart("/applications/{id}/documents/PAN", id)
                        .file(new MockMultipartFile("file", "pan.pdf", "application/pdf", "hello".getBytes()))
                        .with(as("NIVARA", "SALES")))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.detail", containsString("PDF, JPEG or PNG")));

        // ITR is not required for a salaried applicant
        mvc.perform(multipart("/applications/{id}/documents/ITR", id)
                        .file(new MockMultipartFile("file", "itr.pdf", "application/pdf", PDF))
                        .with(as("NIVARA", "SALES")))
           .andExpect(status().isBadRequest());
    }

    @Test
    void uploadedFile_canBeDownloaded() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 3);
        upload(id, "NIVARA", "PAN");

        int docId = JsonPath.<List<Integer>>read(checklist(id, "NIVARA"),
                "$.items[?(@.type=='PAN')].documentId").get(0);

        mvc.perform(get("/documents/{d}/file", docId).with(as("NIVARA", "CREDIT")))
           .andExpect(status().isOk())
           .andExpect(content().contentType("application/pdf"))
           .andExpect(content().bytes(PDF));
    }

    @Test
    void rejectedDocument_blocksVerification_untilReuploaded() throws Exception {
        int id = create("NIVARA", RAVI);
        toVerification(id, "NIVARA", 3);                                  // at DOC_VERIFICATION

        int panId = JsonPath.<List<Integer>>read(checklist(id, "NIVARA"),
                "$.items[?(@.type=='PAN')].documentId").get(0);

        // reject needs a reason
        mvc.perform(post("/documents/{d}/reject", panId).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}"))
           .andExpect(status().isBadRequest());

        mvc.perform(post("/documents/{d}/reject", panId).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Image is blurred\"}"))
           .andExpect(jsonPath("$.status").value("REJECTED"))
           .andExpect(jsonPath("$.rejectionReason").value("Image is blurred"));

        // sales can't review
        mvc.perform(post("/documents/{d}/verify", panId).with(as("NIVARA", "SALES")))
           .andExpect(status().isForbidden());

        verifyAll(id, "NIVARA");                                          // verifies the others
        mvc.perform(post("/applications/{id}/move", id).with(as("NIVARA", "CREDIT")))
           .andExpect(status().isConflict())
           .andExpect(jsonPath("$.detail", containsString("PAN card")));

        // send back, re-upload, verify, move on
        mvc.perform(post("/applications/{id}/send-back", id).with(as("NIVARA", "CREDIT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStage\":\"DOC_COLLECTION\",\"reason\":\"PAN re-upload needed\",\"category\":\"DOCUMENT_UNCLEAR\"}"))
           .andExpect(status().isOk());
        upload(id, "NIVARA", "PAN");
        move(id, "NIVARA", "SALES", 1);
        verifyAll(id, "NIVARA");
        move(id, "NIVARA", "CREDIT", 1);

        mvc.perform(get("/applications/{id}", id).with(as("NIVARA", "CREDIT")))
           .andExpect(jsonPath("$.currentStage").value("CAM"));
    }
}