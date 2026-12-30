package com.ram.los.controller;

import com.ram.los.dto.DocumentChecklist;
import com.ram.los.dto.DocumentItem;
import com.ram.los.dto.ReasonRequest;
import com.ram.los.enums.ViewedItem;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.AutopilotService;
import com.ram.los.service.DocumentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documents;
    private final AutopilotService autopilot;
    private final AccessLogService accessLog;

    @GetMapping("/applications/{id}/documents")
    public DocumentChecklist checklist(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        DocumentChecklist out = documents.checklist(id, user);
        accessLog.file(id, user);
        return out;
    }

    @PostMapping(value = "/applications/{id}/documents/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentItem upload(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                               @PathVariable String type, @RequestParam("file") MultipartFile file) {
        CurrentUser user = CurrentUser.from(jwt);
        DocumentItem item = documents.upload(id, type, file, user);
        autopilot.run(id, user);
        return item;
    }

    @GetMapping("/documents/{docId}/file")
    public ResponseEntity<byte[]> file(@AuthenticationPrincipal Jwt jwt, @PathVariable Long docId) {
        CurrentUser user = CurrentUser.from(jwt);
        DocumentService.FileDownload f = documents.download(docId, user);
        accessLog.viewed(documents.applicationOf(docId, user), ViewedItem.DOCUMENT, f.fileName(), user);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(f.fileName(), StandardCharsets.UTF_8).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(f.content());
    }

    @PostMapping("/documents/{docId}/verify")
    public DocumentItem verify(@AuthenticationPrincipal Jwt jwt, @PathVariable Long docId) {
        CurrentUser user = CurrentUser.from(jwt);
        DocumentItem item = documents.verify(docId, user);
        autopilot.run(documents.applicationOf(docId, user), user);
        return item;
    }

    @PostMapping("/documents/{docId}/reject")
    public DocumentItem reject(@AuthenticationPrincipal Jwt jwt, @PathVariable Long docId,
                               @Valid @RequestBody ReasonRequest req) {
        return documents.reject(docId, req.reason(), CurrentUser.from(jwt));
    }
}