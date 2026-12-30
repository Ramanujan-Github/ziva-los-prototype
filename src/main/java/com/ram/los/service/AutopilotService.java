package com.ram.los.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.dto.NextStepView;
import com.ram.los.entity.Application;
import com.ram.los.entity.FormSubmission;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.FormStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.integration.IntegrationInputException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Moves a file on by itself. After a user finishes something, it runs the checks marked auto-run
 * and leaves every stage marked auto-move that is complete, stopping where a person is needed.
 *
 * It is not transactional on purpose: the user's own action is already saved, and each step here
 * is saved on its own, so a problem in the autopilot never undoes anyone's work.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutopilotService {

    private static final String NAME = "autopilot";

    private final ApplicationRepository appRepo;
    private final FormSubmissionRepository formRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final WorkflowService workflow;
    private final IntegrationService integrations;

    @Value("${los.autopilot.enabled:true}")
    private boolean enabled;

    /** Call after a user's action was saved. */
    public void run(Long appId, CurrentUser user) {
        if (!enabled) return;
        try {
            ClientConfig cfg = config(user.clientId());
            for (int i = 0; i < cfg.stages().size(); i++)
                if (!advance(workflow.getApplication(appId, user), cfg)) return;
        } catch (RuntimeException e) {          // e.g. someone else acted on the file at the same moment
            log.warn("Autopilot stopped on application {}: {}", appId, e.toString());
        }
    }

    /** What the file is waiting for, for the application page. */
    public NextStepView next(Long appId, CurrentUser user) {
        Application app = workflow.getApplication(appId, user);
        if (app.getStatus() != AppStatus.ACTIVE) return new NextStepView(false, null, List.of());
        ClientConfig cfg = config(app.getClientId());
        StageConfig stage = stage(app, cfg);
        List<String> blockers = new ArrayList<>(workflow.blockers(app));
        if (!cfg.creditVisibleTo(user.role()))
            blockers.replaceAll(b -> b.startsWith(ObligationService.QUESTION) ? "Credit has questions for the customer" : b);
        boolean automatic = automatic(stage);
        // checks the autopilot will run by itself are not something anyone has to do
        if (automatic)
            integrations.dueForAutoRun(app, submittedAt(app, stage).orElse(null))
                    .forEach(kind -> blockers.remove(IntegrationService.notRunYet(kind)));
        if (automatic && blockers.isEmpty() && !confirmed(app, stage))
            blockers.add("This file was sent back. Check \"" + cfg.forms().get(stage.form()).title()
                    + "\" and submit it again");
        return new NextStepView(automatic, stage.role(), blockers);
    }

    /** One step. False when the file has to wait. */
    private boolean advance(Application app, ClientConfig cfg) {
        if (app.getStatus() != AppStatus.ACTIVE) return false;
        StageConfig stage = stage(app, cfg);
        if (!automatic(stage) || !confirmed(app, stage)) return false;

        runChecks(app, stage);
        // a check can change the application, so read it again
        Application fresh = appRepo.findById(app.getId()).orElseThrow();
        if (!workflow.blockers(fresh).isEmpty()) return false;

        workflow.move(app.getId(), "Stage complete", as(stage, app));
        return true;
    }

    private void runChecks(Application app, StageConfig stage) {
        LocalDateTime since = submittedAt(app, stage).orElse(null);
        for (IntegrationKind kind : integrations.dueForAutoRun(app, since)) {
            try {
                integrations.run(app.getId(), kind,
                        new CurrentUser(NAME, integrations.roleFor(app, kind), app.getClientId()));
            } catch (IntegrationInputException e) {
                log.info("Autopilot skipped {} on application {}: {}", kind, app.getId(), e.getMessage());
            }
        }
    }

    /**
     * True if the stage's form was submitted, and not only before the last send-back: a file that
     * was sent back must be looked at again at each stage, not rushed through on old answers.
     */
    private boolean confirmed(Application app, StageConfig stage) {
        if (stage.form() == null) return true;
        LocalDateTime submitted = submittedAt(app, stage).orElse(null);
        if (submitted == null) return false;
        return historyRepo.findByApplicationIdOrderByActedAtAsc(app.getId()).stream()
                .filter(h -> h.getAction() == HistoryAction.SEND_BACK)
                .map(StageHistory::getActedAt)
                .noneMatch(sentBack -> sentBack.isAfter(submitted));
    }

    private Optional<LocalDateTime> submittedAt(Application app, StageConfig stage) {
        if (stage.form() == null) return Optional.empty();
        return formRepo.findByApplicationIdAndFormKey(app.getId(), stage.form())
                .filter(f -> f.getStatus() == FormStatus.SUBMITTED)
                .map(FormSubmission::getSubmittedAt);
    }

    private boolean automatic(StageConfig stage) {
        return enabled && Boolean.TRUE.equals(stage.autoMove());
    }

    private static CurrentUser as(StageConfig stage, Application app) {
        return new CurrentUser(NAME, stage.role(), app.getClientId());
    }

    private static StageConfig stage(Application app, ClientConfig cfg) {
        return cfg.stages().stream().filter(s -> s.name().equals(app.getCurrentStage())).findFirst().orElseThrow();
    }

    private ClientConfig config(String clientId) {
        return props.clients().get(clientId.toLowerCase());
    }
}
