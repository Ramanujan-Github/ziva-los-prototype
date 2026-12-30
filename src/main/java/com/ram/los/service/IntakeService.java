package com.ram.los.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.ckyc.CkycRecord;
import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.RuleConfig;
import com.ram.los.dto.CkycSearchRequest;
import com.ram.los.dto.CkycView;
import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.EligibilityView;
import com.ram.los.dto.EligibilityView.Result;
import com.ram.los.dto.IntakeCreateRequest;
import com.ram.los.dto.IntakeEligibilityRequest;
import com.ram.los.dto.IntakeManualRequest;
import com.ram.los.dto.IntakeQrRequest;
import com.ram.los.dto.IntakeStartRequest;
import com.ram.los.dto.IntakeView;
import com.ram.los.dto.IntakeView.Check;
import com.ram.los.dto.IntakeView.Step;
import com.ram.los.entity.Application;
import com.ram.los.entity.LeadIntake;
import com.ram.los.enums.CkycIdType;
import com.ram.los.enums.CkycStatus;
import com.ram.los.enums.ConsentPurpose;
import com.ram.los.enums.IdentitySource;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.enums.Role;
import com.ram.los.exception.BadRequestException;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.FormValidationException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.identity.AadhaarQrReader;
import com.ram.los.identity.AadhaarQrReader.QrResult;
import com.ram.los.identity.DigiLockerProvider;
import com.ram.los.identity.DigiLockerProvider.AadhaarDetails;
import com.ram.los.identity.DigiLockerProvider.StartResult;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.repository.LeadIntakeRepository;
import com.ram.los.security.CurrentUser;

import lombok.extern.slf4j.Slf4j;

/**
 * Quick start: check the PAN, get the identity from the first source that works, fetch the
 * credit report and bank statements, then create the lead from the reviewed result.
 */
@Slf4j
@Service
public class IntakeService {

    private static final int MAX_OTP_ATTEMPTS = 3;
    private static final int USE_WITHIN_MINUTES = 60;

    private final LeadIntakeRepository repo;
    private final FormSubmissionRepository formRepo;
    private final LosProperties props;
    private final FormEngine engine;
    private final CkycService ckyc;
    private final ConsentService consents;
    private final IntegrationService integrations;
    private final WorkflowService workflow;
    private final CreditCalc creditCalc;
    private final RuleEngine rules;
    private final Map<String, DigiLockerProvider> digilockers = new HashMap<>();
    private final Map<String, AadhaarQrReader> qrReaders = new HashMap<>();

    public IntakeService(LeadIntakeRepository repo, FormSubmissionRepository formRepo, LosProperties props,
                         FormEngine engine, CkycService ckyc, ConsentService consents, IntegrationService integrations,
                         WorkflowService workflow, CreditCalc creditCalc, RuleEngine rules,
                         List<DigiLockerProvider> digilockers,
                         List<AadhaarQrReader> qrReaders) {
        this.repo = repo;
        this.formRepo = formRepo;
        this.props = props;
        this.engine = engine;
        this.ckyc = ckyc;
        this.consents = consents;
        this.integrations = integrations;
        this.workflow = workflow;
        this.creditCalc = creditCalc;
        this.rules = rules;
        digilockers.forEach(p -> this.digilockers.put(p.provider(), p));
        qrReaders.forEach(p -> this.qrReaders.put(p.provider(), p));
    }

    /** Used by the config check. */
    public boolean hasProvider(IdentitySource source, String name) {
        return switch (source) {
            case DIGILOCKER -> digilockers.containsKey(name);
            case AADHAAR_QR -> qrReaders.containsKey(name);
            case CKYC, MANUAL -> true;
        };
    }

    // ================= start =================

    @Transactional
    public IntakeView start(IntakeStartRequest req, CurrentUser user) {
        if (user.role() != Role.SALES) throw new ForbiddenActionException("Only SALES can create applications");
        ClientConfig cfg = config(user);
        if (cfg.quickStart() == null) throw new NotFoundException("Quick start is not set up for this client");
        needConsent(req.consent());

        IntegrationResult pan = integrations.check(cfg, IntegrationKind.PAN_VERIFY, context(req.pan(), null));
        if (pan.status() != IntegrationStatus.SUCCESS) throw new FormValidationException(Map.of("pan", pan.summary()));

        LocalDateTime now = LocalDateTime.now();
        repo.deleteByApplicationIdIsNullAndCreatedAtBefore(now.minusDays(1));

        LeadIntake in = new LeadIntake();
        in.setClientId(user.clientId());
        in.setStartedBy(user.actor());
        in.setPan(req.pan());
        in.setMobile(req.mobile());
        in.setLoanAmount(req.loanAmount());
        in.setDigilockerAttempts(0);
        in.setOutcomes("{}");
        in.setPanResult(write(pan));
        in.setCreatedAt(now);

        String message = null;
        if (cfg.quickStart().identitySources().contains(IdentitySource.CKYC)) {
            CkycView found = ckyc.search(new CkycSearchRequest(CkycIdType.PAN, req.pan(), req.mobile()), user);
            in.setCkycId(found.id());
            message = found.message();
            failIfOver(in, found);
        }
        LeadIntake saved = repo.save(in);
        consents.record(ConsentPurpose.IDENTITY, ref(saved), user);
        return view(saved, message, user);
    }

    // ================= identity sources =================

    @Transactional
    public IntakeView ckycOtp(Long id, boolean consent, CurrentUser user) {
        LeadIntake in = at(id, IdentitySource.CKYC, user);
        CkycView v = ckyc.sendOtp(in.getCkycId(), consent, user);
        failIfOver(in, v);
        return view(repo.save(in), v.message(), user);
    }

    @Transactional
    public IntakeView ckycFetch(Long id, String otp, CurrentUser user) {
        LeadIntake in = at(id, IdentitySource.CKYC, user);
        CkycView v = ckyc.download(in.getCkycId(), otp, user);
        failIfOver(in, v);
        if (v.status() == CkycStatus.FETCHED) {
            Map<String, Object> data = new LinkedHashMap<>(v.record());
            data.put("ckycNumber", v.maskedNumber());
            identified(in, IdentitySource.CKYC, data, user);
        }
        return view(repo.save(in), v.message(), user);
    }

    private void failIfOver(LeadIntake in, CkycView v) {
        switch (v.status()) {
            case NOT_FOUND -> failed(in, IdentitySource.CKYC, "No record found");
            case UNAVAILABLE -> failed(in, IdentitySource.CKYC, "Service not responding");
            case FAILED -> failed(in, IdentitySource.CKYC, "Too many wrong OTPs");
            default -> { }
        }
    }

    @Transactional
    public IntakeView digilockerOtp(Long id, boolean consent, CurrentUser user) {
        LeadIntake in = at(id, IdentitySource.DIGILOCKER, user);
        needConsent(consent);
        StartResult r = digilockers.get(config(user).quickStart().provider()).start(in.getMobile());
        if (r.available()) in.setDigilockerRef(r.reference());
        else failed(in, IdentitySource.DIGILOCKER, r.message());
        return view(repo.save(in), r.message(), user);
    }

    /** A wrong OTP is counted, not thrown: an exception would roll the count back. */
    @Transactional
    public IntakeView digilockerFetch(Long id, String otp, CurrentUser user) {
        LeadIntake in = at(id, IdentitySource.DIGILOCKER, user);
        if (in.getDigilockerRef() == null) throw new WorkflowException("Send the OTP first");

        AadhaarDetails d = digilockers.get(config(user).quickStart().provider()).fetch(in.getDigilockerRef(), otp);
        String message = "Details fetched from DigiLocker";
        if (d != null) {
            identified(in, IdentitySource.DIGILOCKER, aadhaarData(d), user);
        } else {
            in.setDigilockerAttempts(in.getDigilockerAttempts() + 1);
            int left = MAX_OTP_ATTEMPTS - in.getDigilockerAttempts();
            message = left > 0 ? "Wrong OTP. " + left + (left == 1 ? " try left" : " tries left") : "Too many wrong OTPs";
            if (left <= 0) failed(in, IdentitySource.DIGILOCKER, message);
        }
        return view(repo.save(in), message, user);
    }

    @Transactional
    public IntakeView aadhaarQr(Long id, IntakeQrRequest req, CurrentUser user) {
        LeadIntake in = at(id, IdentitySource.AADHAAR_QR, user);
        if (!req.faceMatched()) throw new BadRequestException("Compare the customer with the photo on the card first");

        QrResult r = qrReaders.get(config(user).quickStart().provider()).read(req.qrText().trim());
        String message = switch (r.status()) {
            case VALID -> {
                identified(in, IdentitySource.AADHAAR_QR, aadhaarData(r.details()), user);
                yield "Aadhaar QR is genuine";
            }
            case UNREADABLE -> "The QR code could not be read. Try again, or move on";
            case ALTERED -> {
                failed(in, IdentitySource.AADHAAR_QR, "QR signature is not valid");
                yield "This QR code was not signed by UIDAI. Check the original card carefully";
            }
        };
        return view(repo.save(in), message, user);
    }

    @Transactional
    public IntakeView manual(Long id, IntakeManualRequest req, CurrentUser user) {
        LeadIntake in = at(id, IdentitySource.MANUAL, user);
        if (!req.originalsSeen()) throw new BadRequestException("Check the original documents first");
        Map<String, Object> data = new CkycRecord(req.fullName().trim(), req.dateOfBirth().toString(), req.gender(),
                null, null, null, null, req.currentAddress().trim(), null, null).asMap();
        identified(in, IdentitySource.MANUAL, data, user);
        return view(repo.save(in), null, user);
    }

    /** Moves on from a source the customer can't or won't use. */
    @Transactional
    public IntakeView skip(Long id, IdentitySource source, CurrentUser user) {
        LeadIntake in = at(id, source, user);
        if (source == IdentitySource.MANUAL) throw new WorkflowException("Manual entry is the last option");
        failed(in, source, "Skipped");
        return view(repo.save(in), null, user);
    }

    // ================= credit report and bank statements =================

    @Transactional
    public IntakeView creditReport(Long id, boolean consent, CurrentUser user) {
        LeadIntake in = identifiedIntake(id, user);
        needConsent(consent);
        consents.record(ConsentPurpose.CREDIT_REPORT, ref(in), user);
        if (in.getBureauResult() == null)                       // paid, and recorded on the customer's file: once only
            in.setBureauResult(write(integrations.check(config(user), IntegrationKind.BUREAU_PULL, context(in))));
        return view(repo.save(in), null, user);
    }

    @Transactional
    public IntakeView bankStatements(Long id, boolean consent, CurrentUser user) {
        LeadIntake in = identifiedIntake(id, user);
        needConsent(consent);
        consents.record(ConsentPurpose.BANK_STATEMENTS, ref(in), user);
        if (in.getBankResult() == null)
            in.setBankResult(write(integrations.check(config(user), IntegrationKind.ACCOUNT_AGGREGATOR, context(in))));
        return view(repo.save(in), null, user);
    }

    // ================= early eligibility =================

    /** The client's own FOIR, LTV and rules, applied before the lead exists. Credit still decides. */
    @Transactional(readOnly = true)
    public EligibilityView eligibility(Long id, IntakeEligibilityRequest req, CurrentUser user) {
        LeadIntake in = identifiedIntake(id, user);
        ClientConfig cfg = config(user);
        Application draft = new Application();
        draft.setEmploymentType(req.employmentType());
        draft.setIncome(req.income());
        draft.setExistingEmi(req.existingEmi());
        draft.setPropertyValue(req.propertyValue());
        draft.setLoanAmount(req.loanAmount());
        draft.setTenureMonths(req.tenureMonths());
        draft.setCibilScore(req.cibilScore());

        CreditSummary credit = creditCalc.summarize(draft, cfg);
        if (credit.maxByFoir().signum() <= 0)
            return new EligibilityView(Result.NOT_ELIGIBLE,
                    List.of("Existing EMIs already use up the income allowed for repayments"));

        List<String> reasons = new ArrayList<>();
        if (!credit.withinFoir()) reasons.add("EMIs would take too much of the monthly income. Try a smaller loan or a longer tenure");
        if (!credit.withinLtv()) reasons.add("The loan is too large for this property's value");
        if (cfg.rules() != null)
            for (RuleConfig r : cfg.rules())
                if (rules.matches(draft, r.field(), r.op(), r.value())) reasons.add(inWords(r) + ", so an extra check is needed");
        if (!check(in.getPanResult()).passed()) reasons.add("The PAN is in a different name");
        if (in.getIdentitySource() == IdentitySource.MANUAL) reasons.add("Identity details were typed by hand");
        if (ObligationService.lines(response(in.getBureauResult()), response(in.getBankResult()), cfg).stream()
                .anyMatch(l -> l.seen() == ObligationMatcher.Seen.BANK_ONLY))
            reasons.add("Regular payments in the bank statements are not on the credit report. Ask the customer about them");
        return new EligibilityView(reasons.isEmpty() ? Result.LIKELY : Result.NEEDS_REVIEW, reasons);
    }

    private static String inWords(RuleConfig r) {
        String field = switch (r.field()) {
            case "cibilScore" -> "CIBIL score";
            case "loanAmount" -> "Loan amount";
            case "income" -> "Income";
            default -> "Employment type";
        };
        String value = r.value().equals("SELF_EMP") ? "self-employed" : r.value().toLowerCase();
        return field + switch (r.op()) {
            case LT -> " is below ";
            case GT -> " is above ";
            case EQ -> " is ";
        } + value;
    }

    // ================= create the lead =================

    @Transactional
    public Application create(Long id, IntakeCreateRequest req, CurrentUser user) {
        LeadIntake in = identifiedIntake(id, user);
        if (in.getIdentityAt().isBefore(LocalDateTime.now().minusMinutes(USE_WITHIN_MINUTES)))
            throw new WorkflowException("These details were fetched over an hour ago. Start again");

        Map<String, Object> bureau = response(in.getBureauResult());
        Map<String, String> errors = new LinkedHashMap<>();
        Integer score = req.cibilScore();
        if (bureau != null) {
            score = FormEngine.toNumber(bureau.get("score")).intValueExact();
            BigDecimal reported = FormEngine.toNumber(bureau.get("totalEmi"));
            if (req.existingEmi().compareTo(reported) < 0)
                errors.put("existingEmi", "Can't be less than the ₹" + reported.toPlainString() + " on the credit report");
        } else if (score == null) {
            errors.put("cibilScore", "Required, because the credit report was not fetched");
        }
        boolean moved = !req.addressIsCurrent();
        if (moved && (req.newAddress() == null || req.newAddress().isBlank()))
            errors.put("newAddress", "Enter the current address");
        if (!errors.isEmpty()) throw new FormValidationException(errors);

        Map<String, Object> identity = engine.read(in.getIdentityData());
        if (moved) {
            identity.put("addressOnRecord", identity.get("currentAddress"));
            identity.put("currentAddress", req.newAddress().trim());
            in.setIdentityData(engine.write(identity));
        }

        // a figure above the report can only have come from the customer
        BigDecimal reportedEmi = bureau == null ? BigDecimal.ZERO : FormEngine.toNumber(bureau.get("totalEmi"));
        BigDecimal declared = req.existingEmi().compareTo(reportedEmi) > 0 ? req.existingEmi() : req.declaredEmi();

        Application app = workflow.createVerified(new CreateApplicationRequest(
                identity.get("fullName").toString(), req.employmentType(), req.income(), req.existingEmi(),
                req.propertyValue(), req.loanAmount(), req.tenureMonths(), score, null), declared, auditNote(in, moved), user);
        in.setApplicationId(app.getId());
        repo.save(in);
        consents.attach(ref(in), app.getId());

        // the checks already done count towards the stages that require them
        attach(app, IntegrationKind.PAN_VERIFY, in.getPanResult(), user);
        attach(app, IntegrationKind.BUREAU_PULL, in.getBureauResult(), user);
        attach(app, IntegrationKind.ACCOUNT_AGGREGATOR, in.getBankResult(), user);
        log.info("Application {} created by quick start {} using {}", app.getId(), id, in.getIdentitySource());
        return app;
    }

    private void attach(Application app, IntegrationKind kind, String result, CurrentUser user) {
        if (result != null) integrations.attach(app, kind, result(result), user);
    }

    private String auditNote(LeadIntake in, boolean moved) {
        String tried = engine.read(in.getOutcomes()).entrySet().stream()
                .map(e -> IdentitySource.valueOf(e.getKey()).title() + ": " + e.getValue())
                .collect(Collectors.joining("; "));
        return "Quick start. Identity from " + in.getIdentitySource().title()
                + (tried.isEmpty() ? "" : " (" + tried + ")")
                + (moved ? ". Customer gave a new address" : "");
    }

    // ================= helpers =================

    /** How consents refer to a quick start. */
    private static String ref(LeadIntake in) {
        return "intake:" + in.getId();
    }

    /** Stores the identity, then checks the PAN again now that there is a name to compare. */
    private void identified(LeadIntake in, IdentitySource source, Map<String, Object> data, CurrentUser user) {
        in.setIdentitySource(source);
        in.setIdentityData(engine.write(data));
        in.setIdentityAt(LocalDateTime.now());
        in.setPanResult(write(integrations.check(config(user), IntegrationKind.PAN_VERIFY, context(in))));
    }

    private static Map<String, Object> aadhaarData(AadhaarDetails d) {
        Map<String, Object> data = d.record().asMap();
        data.put("aadhaarLast4", d.aadhaarLast4());
        return data;
    }

    private void failed(LeadIntake in, IdentitySource source, String why) {
        Map<String, Object> outcomes = engine.read(in.getOutcomes());
        outcomes.put(source.name(), why);
        in.setOutcomes(engine.write(outcomes));
    }

    /** The next source to try: the first in the client's order that hasn't failed. */
    private IdentitySource current(LeadIntake in, ClientConfig cfg) {
        if (in.getIdentitySource() != null) return null;
        Map<String, Object> outcomes = engine.read(in.getOutcomes());
        return cfg.quickStart().identitySources().stream()
                .filter(s -> !outcomes.containsKey(s.name())).findFirst().orElse(IdentitySource.MANUAL);
    }

    private LeadIntake at(Long id, IdentitySource source, CurrentUser user) {
        LeadIntake in = open(id, user);
        if (current(in, config(user)) != source) throw new WorkflowException(source.title() + " is not the current step");
        return in;
    }

    private LeadIntake identifiedIntake(Long id, CurrentUser user) {
        LeadIntake in = open(id, user);
        if (in.getIdentitySource() == null) throw new WorkflowException("Get the customer's identity details first");
        return in;
    }

    private LeadIntake open(Long id, CurrentUser user) {
        LeadIntake in = repo.findById(id)
                .filter(x -> x.getClientId().equals(user.clientId()) && x.getStartedBy().equals(user.actor()))
                .orElseThrow(() -> new NotFoundException("Quick start " + id + " not found"));
        if (in.getApplicationId() != null)
            throw new WorkflowException("Application " + in.getApplicationId() + " was already created from this");
        return in;
    }

    private static void needConsent(boolean consent) {
        if (!consent) throw new BadRequestException("The customer must agree first");
    }

    private ClientConfig config(CurrentUser user) {
        return props.clients().get(user.clientId().toLowerCase());
    }

    private IntegrationContext context(LeadIntake in) {
        return context(in.getPan(), engine.read(in.getIdentityData()).get("fullName").toString());
    }

    /** Lets the existing integrations run before there is an application. */
    private static IntegrationContext context(String pan, String name) {
        Application draft = new Application();
        draft.setApplicantName(name);
        return new IntegrationContext(draft, Map.of("lead", Map.of("pan", pan)));
    }

    private String write(IntegrationResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", r.status().name());
        m.put("summary", r.summary());
        m.put("request", r.request());
        m.put("response", r.response());
        return engine.write(m);
    }

    @SuppressWarnings("unchecked")
    private IntegrationResult result(String json) {
        Map<String, Object> m = engine.read(json);
        return new IntegrationResult(IntegrationStatus.valueOf(m.get("status").toString()), (String) m.get("summary"),
                (Map<String, Object>) m.get("request"), (Map<String, Object>) m.get("response"), Map.of());
    }

    private Map<String, Object> response(String json) {
        return json == null ? null : result(json).response();
    }

    private Check check(String json) {
        if (json == null) return null;
        IntegrationResult r = result(json);
        return new Check(r.status() == IntegrationStatus.SUCCESS, r.summary(), r.response());
    }

    /** A credit or bank check, without the details for those who may not see them. */
    private Check check(String json, IntegrationKind kind, ClientConfig cfg, CurrentUser user) {
        if (json == null || cfg.creditVisibleTo(user.role())) return check(json);
        IntegrationResult r = result(json);
        return new Check(r.status() == IntegrationStatus.SUCCESS, CreditPrivacy.summary(r.status()),
                CreditPrivacy.response(kind, r.response()));
    }

    private IntakeView view(LeadIntake in, String message, CurrentUser user) {
        ClientConfig cfg = config(user);
        IdentitySource current = current(in, cfg);
        Map<String, Object> outcomes = engine.read(in.getOutcomes());
        List<Step> steps = new ArrayList<>();
        for (IdentitySource s : cfg.quickStart().identitySources()) {
            Object why = outcomes.get(s.name());
            String state = s == in.getIdentitySource() ? "DONE" : why != null ? "FAILED" : s == current ? "CURRENT" : "WAITING";
            steps.add(new Step(s, s.title(), state, why == null ? null : why.toString()));
        }
        return new IntakeView(in.getId(), in.getPan(), in.getMobile(), in.getLoanAmount(), check(in.getPanResult()),
                steps, current, message,
                current == IdentitySource.CKYC ? ckyc.get(in.getCkycId(), user) : null,
                in.getDigilockerRef() != null,
                in.getIdentitySource(), in.getIdentityData() == null ? null : engine.read(in.getIdentityData()),
                integrations.offers(cfg, IntegrationKind.BUREAU_PULL), check(in.getBureauResult(), IntegrationKind.BUREAU_PULL, cfg, user),
                integrations.offers(cfg, IntegrationKind.ACCOUNT_AGGREGATOR), check(in.getBankResult(), IntegrationKind.ACCOUNT_AGGREGATOR, cfg, user),
                formRepo.findMatches("lead", "pan", in.getPan(), in.getClientId(), -1L));
    }
}
