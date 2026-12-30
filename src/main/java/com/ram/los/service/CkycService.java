package com.ram.los.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.ckyc.CkycProvider;
import com.ram.los.ckyc.CkycProvider.OtpResult;
import com.ram.los.ckyc.CkycProvider.SearchResult;
import com.ram.los.ckyc.CkycRecord;
import com.ram.los.ckyc.CkycUnavailableException;
import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CkycSearchRequest;
import com.ram.los.dto.CkycView;
import com.ram.los.entity.CkycSession;
import com.ram.los.enums.CkycIdType;
import com.ram.los.enums.CkycStatus;
import com.ram.los.enums.ConsentPurpose;
import com.ram.los.enums.Role;
import com.ram.los.exception.BadRequestException;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.FormValidationException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.CkycSessionRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.security.CurrentUser;

import lombok.extern.slf4j.Slf4j;

/** Fetches a customer's details from CKYC before the lead exists, with the customer's consent. */
@Slf4j
@Service
public class CkycService {

    private static final int MAX_OTP_SENDS = 3;
    private static final int MAX_OTP_ATTEMPTS = 3;
    private static final int USE_WITHIN_MINUTES = 30;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

    private final CkycSessionRepository repo;
    private final FormSubmissionRepository formRepo;
    private final LosProperties props;
    private final FormEngine engine;
    private final ConsentService consents;
    private final Map<String, CkycProvider> providers = new HashMap<>();

    public CkycService(CkycSessionRepository repo, FormSubmissionRepository formRepo,
                       LosProperties props, FormEngine engine, ConsentService consents, List<CkycProvider> all) {
        this.repo = repo;
        this.formRepo = formRepo;
        this.props = props;
        this.engine = engine;
        this.consents = consents;
        all.forEach(p -> providers.put(p.provider(), p));
    }

    /** True if an implementation exists with this name (used by the config check). */
    public boolean hasProvider(String name) {
        return providers.containsKey(name);
    }

    // ================= the three steps =================

    @Transactional
    public CkycView search(CkycSearchRequest req, CurrentUser user) {
        if (user.role() != Role.SALES) throw new ForbiddenActionException("Only SALES can create applications");
        ClientConfig cfg = props.clients().get(user.clientId().toLowerCase());
        if (cfg == null || cfg.ckyc() == null) throw new NotFoundException("CKYC is not set up for this client");

        String idNumber = req.idNumber().trim().toUpperCase(Locale.ROOT);
        boolean byPan = req.idType() == CkycIdType.PAN;
        if (!idNumber.matches(byPan ? "[A-Z]{5}[0-9]{4}[A-Z]" : "[0-9]{14}"))
            throw new FormValidationException(Map.of("idNumber",
                    byPan ? "Must be a PAN, e.g. ABCPK1234F" : "Must be a 14-digit CKYC number"));

        repo.deleteByApplicationIdIsNullAndCreatedAtBefore(LocalDateTime.now().minusDays(1));

        CkycSession s = new CkycSession();
        s.setClientId(user.clientId());
        s.setStartedBy(user.actor());
        s.setProvider(cfg.ckyc().provider());
        s.setIdType(req.idType());
        s.setSearchPan(byPan ? idNumber : null);
        s.setMobile(req.mobile());
        s.setOtpSends(0);
        s.setOtpAttempts(0);
        s.setCreatedAt(LocalDateTime.now());
        try {
            SearchResult r = provider(s).search(req.idType(), idNumber);
            s.setReference(r.reference());
            s.setMaskedNumber(r.maskedNumber());
            s.setMaskedName(r.maskedName());
            set(s, r.found() ? CkycStatus.FOUND : CkycStatus.NOT_FOUND,
                    r.found() ? "CKYC record found" : "No CKYC record found for this number");
        } catch (CkycUnavailableException e) {
            unavailable(s, e);
        }
        return view(repo.save(s));
    }

    @Transactional
    public CkycView sendOtp(Long id, boolean consent, CurrentUser user) {
        CkycSession s = open(id, user, CkycStatus.FOUND, CkycStatus.OTP_SENT);
        if (!consent) throw new BadRequestException("The customer must agree before their record is fetched");
        if (s.getOtpSends() >= MAX_OTP_SENDS) throw new WorkflowException("The OTP was already sent " + MAX_OTP_SENDS + " times");
        consents.record(ConsentPurpose.IDENTITY, ref(s.getId()), user);
        try {
            OtpResult r = provider(s).sendOtp(s.getReference(), s.getMobile());
            if (r.sent()) {
                s.setOtpSends(s.getOtpSends() + 1);
                set(s, CkycStatus.OTP_SENT, r.message());
            } else {
                s.setMessage(r.message());
            }
        } catch (CkycUnavailableException e) {
            unavailable(s, e);
        }
        return view(repo.save(s));
    }

    /** A wrong OTP is counted, not thrown: an exception would roll the count back. */
    @Transactional
    public CkycView download(Long id, String otp, CurrentUser user) {
        CkycSession s = open(id, user, CkycStatus.OTP_SENT);
        try {
            CkycRecord record = provider(s).download(s.getReference(), otp);
            LocalDateTime now = LocalDateTime.now();
            if (record != null) {
                s.setRecordData(engine.write(record.asMap()));
                s.setConsentAt(now);               // the customer's OTP is the consent
                s.setFetchedAt(now);
                set(s, CkycStatus.FETCHED, "Details fetched from CKYC");
            } else {
                s.setOtpAttempts(s.getOtpAttempts() + 1);
                int left = MAX_OTP_ATTEMPTS - s.getOtpAttempts();
                set(s, left > 0 ? CkycStatus.OTP_SENT : CkycStatus.FAILED,
                        left > 0 ? "Wrong OTP. " + left + (left == 1 ? " try left" : " tries left")
                                : "Too many wrong OTPs");
            }
        } catch (CkycUnavailableException e) {
            unavailable(s, e);
        }
        log.info("CKYC session {} for {} by {}: {}", id, s.getClientId(), user.username(), s.getStatus());
        return view(repo.save(s));
    }

    @Transactional(readOnly = true)
    public CkycView get(Long id, CurrentUser user) {
        return view(open(id, user, CkycStatus.values()));
    }

    // ================= used when the lead is created =================

    /** The session a new lead came from, checked: it is this user's, unused, and not stale. */
    public CkycSession forNewLead(Long id, CurrentUser user) {
        CkycSession s = open(id, user, CkycStatus.values());
        if (s.getStatus() == CkycStatus.FETCHED
                && s.getFetchedAt().isBefore(LocalDateTime.now().minusMinutes(USE_WITHIN_MINUTES)))
            throw new WorkflowException("The CKYC details were fetched over " + USE_WITHIN_MINUTES
                    + " minutes ago. Fetch them again");
        return s;
    }

    /** The name in the fetched record, or null if nothing was fetched. */
    public String fetchedName(CkycSession s) {
        return s.getStatus() == CkycStatus.FETCHED ? (String) engine.read(s.getRecordData()).get("fullName") : null;
    }

    public void link(CkycSession s, Long applicationId) {
        s.setApplicationId(applicationId);
        repo.save(s);
        consents.attach(ref(s.getId()), applicationId);
    }

    /** For the audit trail: where the details came from, and why CKYC wasn't used. */
    public String auditNote(CkycSession s) {
        if (s == null) return "Details entered manually";
        if (s.getStatus() == CkycStatus.FETCHED)
            return "Details fetched from CKYC " + s.getMaskedNumber() + ", customer consent by OTP at "
                    + s.getConsentAt().format(WHEN);
        return "Details entered manually. CKYC: " + switch (s.getStatus()) {
            case NOT_FOUND -> "no record found";
            case UNAVAILABLE -> "service not available";
            case FAILED -> "too many wrong OTPs";
            default -> "record found but not fetched";
        };
    }

    /**
     * What forms can use as kyc.<name> when the lead came straight from CKYC. The verified* values exist only after a fetch, and lock
     * their fields. PAN and mobile typed for the search carry over even when the fetch failed.
     */
    public Map<String, Object> prefillFor(Long applicationId) {
        Map<String, Object> out = new HashMap<>();
        out.put("entryMode", "MANUAL");
        repo.findByApplicationId(applicationId).ifPresent(s -> {
            out.put("mobile", s.getMobile());
            out.put("pan", s.getSearchPan());
            if (s.getStatus() != CkycStatus.FETCHED) return;
            Map<String, Object> r = engine.read(s.getRecordData());
            out.putAll(r);
            out.put("entryMode", "CKYC");
            out.put("verifiedName", r.get("fullName"));
            out.put("verifiedPan", r.get("pan"));
            out.put("verifiedDob", r.get("dateOfBirth"));
            out.put("ckycNumber", s.getMaskedNumber());
            out.put("fetchedAt", s.getConsentAt().format(WHEN));
        });
        return out;
    }

    // ================= helpers =================

    /** How consents refer to a CKYC fetch. */
    static String ref(Long id) {
        return "ckyc:" + id;
    }

    /** A session of this client, started by this user and not yet used, in one of these statuses. */
    private CkycSession open(Long id, CurrentUser user, CkycStatus... allowed) {
        CkycSession s = repo.findById(id)
                .filter(x -> x.getClientId().equals(user.clientId()) && x.getStartedBy().equals(user.actor()))
                .orElseThrow(() -> new NotFoundException("CKYC fetch " + id + " not found"));
        if (s.getApplicationId() != null) throw new WorkflowException("This CKYC fetch was already used for a lead");
        if (!List.of(allowed).contains(s.getStatus()))
            throw new WorkflowException("Not possible now: the CKYC fetch is " + s.getStatus());
        return s;
    }

    private CkycProvider provider(CkycSession s) {
        return providers.get(s.getProvider());
    }

    private void unavailable(CkycSession s, CkycUnavailableException e) {
        log.warn("CKYC via {} failed: {}", s.getProvider(), e.getMessage());
        set(s, CkycStatus.UNAVAILABLE, "The CKYC service is not responding");
    }

    private static void set(CkycSession s, CkycStatus status, String message) {
        s.setStatus(status);
        s.setMessage(message);
    }

    private CkycView view(CkycSession s) {
        Map<String, Object> record = s.getStatus() == CkycStatus.FETCHED ? engine.read(s.getRecordData()) : null;
        Object pan = record == null ? null : record.get("pan");
        List<Long> existing = pan == null ? List.of()
                : formRepo.findMatches("lead", "pan", pan.toString(), s.getClientId(), -1L);
        return new CkycView(s.getId(), s.getStatus(), s.getMessage(), s.getMaskedNumber(), s.getMaskedName(),
                MAX_OTP_ATTEMPTS - s.getOtpAttempts(),
                s.getStatus() == CkycStatus.OTP_SENT && s.getOtpSends() < MAX_OTP_SENDS, record, existing);
    }
}
