package com.ram.los.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.dto.ConsentView;
import com.ram.los.entity.Application;
import com.ram.los.entity.Consent;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.ConsentPurpose;
import com.ram.los.enums.HistoryAction;
import com.ram.los.exception.BadRequestException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.ConsentRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;

/** Keeps a record of every consent. A customer's data is fetched only while a consent for it is valid. */
@Service
@RequiredArgsConstructor
public class ConsentService {

    /** How long a consent lasts. A placeholder until the lender's compliance team sets it. */
    static final int VALID_DAYS = 30;

    private final ConsentRepository repo;
    private final ApplicationRepository appRepo;
    private final StageHistoryRepository historyRepo;

    // ================= before an application exists =================

    /** Records a consent once per source, e.g. a second OTP for the same fetch is the same consent. */
    public void record(ConsentPurpose purpose, String sourceRef, CurrentUser user) {
        LocalDateTime now = LocalDateTime.now();
        if (repo.findBySourceRef(sourceRef).stream().anyMatch(c -> c.getPurpose() == purpose && c.validAt(now))) return;
        save(purpose, sourceRef, null, user, now);
    }

    /** The lead now exists: its consents belong to it. */
    public void attach(String sourceRef, Long applicationId) {
        for (Consent c : repo.findBySourceRef(sourceRef)) {
            c.setApplicationId(applicationId);
            repo.save(c);
        }
    }

    // ================= on an application =================

    public boolean valid(Long applicationId, ConsentPurpose purpose) {
        LocalDateTime now = LocalDateTime.now();
        return repo.findByApplicationIdOrderByIdDesc(applicationId).stream()
                .anyMatch(c -> c.getPurpose() == purpose && c.validAt(now));
    }

    /** Goes ahead on a valid consent, or records the one just given. Otherwise the check may not run. */
    public void require(Application app, ConsentPurpose purpose, boolean givenNow, CurrentUser user) {
        if (valid(app.getId(), purpose)) return;
        if (!givenNow) throw new BadRequestException(purpose.title() + ": the customer must agree first");
        save(purpose, "application:" + app.getId(), app.getId(), user, LocalDateTime.now());
        history(app, "Consent recorded: " + purpose.title(), user);
    }

    @Transactional(readOnly = true)
    public List<ConsentView> list(Long appId, CurrentUser user) {
        scoped(appId, user);
        return repo.findByApplicationIdOrderByIdDesc(appId).stream().map(ConsentView::from).toList();
    }

    /** The customer changed their mind: nothing more is fetched on this consent. What was fetched stays on the file. */
    @Transactional
    public List<ConsentView> withdraw(Long appId, Long consentId, CurrentUser user) {
        Application app = scoped(appId, user);
        Consent c = repo.findById(consentId).filter(x -> appId.equals(x.getApplicationId()))
                .orElseThrow(() -> new NotFoundException("Consent " + consentId + " not found"));
        if (c.getWithdrawnAt() != null) throw new WorkflowException("This consent was already withdrawn");
        c.setWithdrawnAt(LocalDateTime.now());
        c.setWithdrawnBy(user.actor());
        repo.save(c);
        history(app, "Consent withdrawn by the customer: " + c.getPurpose().title(), user);
        return list(appId, user);
    }

    // ================= helpers =================

    private void save(ConsentPurpose purpose, String ref, Long appId, CurrentUser user, LocalDateTime now) {
        Consent c = new Consent();
        c.setClientId(user.clientId());
        c.setSourceRef(ref);
        c.setApplicationId(appId);
        c.setPurpose(purpose);
        c.setWording(purpose.wording());
        c.setGivenAt(now);
        c.setValidUntil(now.plusDays(VALID_DAYS));
        c.setRecordedBy(user.actor());
        repo.save(c);
    }

    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId).filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private void history(Application app, String reason, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setToStage(app.getCurrentStage());
        h.setAction(HistoryAction.CONSENT);
        h.setReason(reason);
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }
}
