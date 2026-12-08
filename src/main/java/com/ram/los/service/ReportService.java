package com.ram.los.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.ReasonCategory;
import com.ram.los.dto.SendBackReport;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.HistoryAction;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ReportService {

    private static final String UNCATEGORISED = "UNCATEGORISED";

    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final ReasonClassifier classifier;

    /** Send-backs of the user's own client, counted by stage and reason category. */
    @Transactional(readOnly = true)
    public SendBackReport sendBacks(CurrentUser user) {
        ClientConfig cfg = props.clients().get(user.clientId().toLowerCase());
        List<ReasonCategory> categories = cfg.sendBackReasons() == null ? List.of() : cfg.sendBackReasons();

        Map<String, String> labels = new LinkedHashMap<>();
        categories.forEach(c -> labels.put(c.code(), c.label()));
        labels.put(UNCATEGORISED, "Uncategorised");

        Map<String, Integer> byCategory = new LinkedHashMap<>();
        Map<String, Integer> byStage = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> matrix = new TreeMap<>();
        List<SendBackReport.Item> recent = new ArrayList<>();
        int inferred = 0;

        List<StageHistory> rows = historyRepo.findByClientAndAction(user.clientId(), HistoryAction.SEND_BACK);
        for (StageHistory h : rows) {
            String category = h.getCategory();
            boolean guessed = false;
            if (category == null) {
                category = classifier.classify(h.getReason(), categories);
                guessed = category != null;
                if (category == null) category = UNCATEGORISED;
            }
            if (guessed) inferred++;

            byCategory.merge(category, 1, Integer::sum);
            byStage.merge(h.getFromStage(), 1, Integer::sum);
            matrix.computeIfAbsent(h.getFromStage(), k -> new LinkedHashMap<>()).merge(category, 1, Integer::sum);
            if (recent.size() < 20)
                recent.add(new SendBackReport.Item(h.getApplicationId(), h.getFromStage(), h.getToStage(),
                        category, guessed, h.getReason(), h.getActedBy(), h.getActedAt()));
        }
        return new SendBackReport(rows.size(), inferred, byCategory, byStage, matrix, labels, recent);
    }
}
