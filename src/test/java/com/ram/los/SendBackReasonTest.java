package com.ram.los;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.ram.los.entity.StageHistory;
import com.ram.los.enums.HistoryAction;
import com.ram.los.repository.StageHistoryRepository;

class SendBackReasonTest extends ApiTestSupport {

    @Autowired
    private StageHistoryRepository historyRepo;

    @Test
    void sendBack_needsAValidReasonCategory() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 1);                                      // -> LOGIN_FEE

        sendBack(id, "NIVARA", "LEAD", "Wrong loan amount entered", null)
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.detail", containsString("reason category")));
        sendBack(id, "NIVARA", "LEAD", "Wrong loan amount entered", "BAD_MOOD")
           .andExpect(status().isBadRequest());

        sendBack(id, "NIVARA", "LEAD", "Wrong loan amount entered", "DATA_ENTRY_ERROR")
           .andExpect(status().isOk());
        mvc.perform(get("/applications/{id}/history", id).with(as("NIVARA", "SALES")))
           .andExpect(jsonPath("$[?(@.action=='SEND_BACK')].category", hasItem("DATA_ENTRY_ERROR")));
    }

    @Test
    void report_countsSendBacksByStageAndCategory_andSortsOldRemarks() throws Exception {
        int id = create("NIVARA", RAVI);
        move(id, "NIVARA", "SALES", 1);                                      // -> LOGIN_FEE
        sendBack(id, "NIVARA", "LEAD", "Applicant name spelt wrong", "DATA_ENTRY_ERROR").andExpect(status().isOk());

        // a send-back recorded before categories existed: only free text
        StageHistory old = new StageHistory();
        old.setApplicationId((long) id);
        old.setFromStage("CAM");
        old.setToStage("DOC_VERIFICATION");
        old.setAction(HistoryAction.SEND_BACK);
        old.setReason("Salary slip shows lower income than declared");
        old.setActedBy("nivara.credit [CREDIT]");
        old.setActedAt(LocalDateTime.now().minusDays(30));
        historyRepo.save(old);

        mvc.perform(get("/reports/send-backs").with(as("NIVARA", "CREDIT")))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.total", greaterThanOrEqualTo(2)))
           .andExpect(jsonPath("$.inferred", greaterThanOrEqualTo(1)))
           .andExpect(jsonPath("$.byCategory.DATA_ENTRY_ERROR", greaterThanOrEqualTo(1)))
           .andExpect(jsonPath("$.matrix.LOGIN_FEE.DATA_ENTRY_ERROR", greaterThanOrEqualTo(1)))
           .andExpect(jsonPath("$.matrix.CAM.INCOME_MISMATCH", greaterThanOrEqualTo(1)))   // sorted from the text
           .andExpect(jsonPath("$.labels.INCOME_MISMATCH").value("Income mismatch"));

        // another client's send-backs are not counted
        mvc.perform(get("/reports/send-backs").with(as("VARTH", "CREDIT")))
           .andExpect(jsonPath("$.recent[*].applicationId").value(org.hamcrest.Matchers.not(hasItem(id))));
    }

    @Test
    void clientsWithoutCategories_canStillSendBackWithJustAReason() throws Exception {
        int id = create("VARTH", RAVI);
        move(id, "VARTH", "SALES", 1);                                       // -> APPLICATION
        sendBack(id, "VARTH", "LEAD", "Wrong vehicle model", null).andExpect(status().isOk());
    }

    private ResultActions sendBack(int id, String client, String toStage, String reason, String category)
            throws Exception {
        Map<String, Object> body = category == null
                ? Map.of("toStage", toStage, "reason", reason)
                : Map.of("toStage", toStage, "reason", reason, "category", category);
        return mvc.perform(post("/applications/{id}/send-back", id).with(as(client, "SALES"))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
